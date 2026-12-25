#!/usr/bin/env python3
"""Rewrite Komiho's MediaTek NPU TFLite models for NeuroPilot compilation.

v2 (2026-12-24): after the first rewrite compiled and ran fully on NPU, the
output was wrong (SPAN black / W2xEx just nearest-neighbour). All custom work
was in the new pixel-shuffle tensors, which were created with the TFLite
`has_rank` flag unset; every tensor in the original/upstream models has it set.
This version mirrors the pixel-shuffle chain produced by the upstream verified
onnx2tf export (rank-4 NCHW-style intermediates + final NHWC transpose) and
sets `has_rank=True` on every new tensor, dropping the unused DEQUANTIZE opcode.
"""
import copy
import os
import sys
import numpy as np

import ai_edge_litert.tools.flatbuffer_utils as fbu

FLOAT32 = 0
INT32 = 2

ALLOWED_OPS = {
    "ADD", "MUL", "BATCH_MATMUL", "FULLY_CONNECTED", "RESHAPE", "TRANSPOSE",
    "RSQRT", "CONCATENATION", "QUANTIZE", "SLICE", "STRIDED_SLICE", "SPLIT",
    "SUB", "TANH", "SOFTMAX", "MEAN", "GELU", "PAD", "LOGISTIC", "SUM",
    "CONV_2D", "DEPTHWISE_CONV_2D", "SQUARED_DIFFERENCE", "RESIZE_BILINEAR",
    "RESIZE_NEAREST_NEIGHBOR", "TRANSPOSE_CONV", "MAX_POOL_2D", "DEQUANTIZE",
    "PADV2", "HARD_SWISH", "AVERAGE_POOL_2D", "REDUCE_MAX", "SQRT", "DIV",
    "CAST", "PRELU", "LEAKY_RELU", "MAXIMUM", "RELU", "ABS", "GREATER",
    "MINIMUM", "TILE", "UNPACK", "LESS", "L2_NORMALIZATION",
}


def make_tensor(name, shape, dtype, buffer):
    t = fbu.TensorT()
    t.name = name.encode()
    t.shape = [int(x) for x in shape]
    t.shapeSignature = None
    t.hasRank = True
    t.type = dtype
    t.buffer = buffer
    t.isVariable = False
    t.quantization = fbu.QuantizationParametersT()
    return t


def make_constant_i32(values, name, buffers):
    buf = fbu.BufferT()
    buf.offset = 0
    buf.size = 0
    buf.data = np.asarray(values, dtype=np.int32).tobytes()
    idx = len(buffers)
    buffers.append(buf)
    return make_tensor(name, [len(values)], INT32, idx)


def make_constant_f32_scalar(value, name, buffers):
    buf = fbu.BufferT()
    buf.offset = 0
    buf.size = 0
    buf.data = np.asarray(value, dtype=np.float32).tobytes()
    idx = len(buffers)
    buffers.append(buf)
    return make_tensor(name, [], FLOAT32, idx)


def make_op(opcode_index, inputs, outputs, template=None):
    op = fbu.OperatorT()
    op.opcodeIndex = opcode_index
    op.inputs = [int(x) for x in inputs]
    op.outputs = [int(x) for x in outputs]
    if template is not None:
        op.builtinOptionsType = template.builtinOptionsType
        op.builtinOptions = copy.deepcopy(template.builtinOptions)
    else:
        op.builtinOptionsType = 0
        op.builtinOptions = None
    return op


def fold_dequantize(m, sg, names, dead, dead_buffers):
    removed = 0
    for op in sg.operators:
        if names[op.opcodeIndex] != "DEQUANTIZE":
            continue
        ti, to = op.inputs[0], op.outputs[0]
        it, ot = sg.tensors[ti], sg.tensors[to]
        if it.type != 1 or ot.type != FLOAT32:
            raise RuntimeError(f"unexpected DEQUANTIZE types in={it.type} out={ot.type}")
        buf = m.buffers[it.buffer]
        if buf.data is None or len(buf.data) == 0:
            raise RuntimeError(f"non-constant DEQUANTIZE input tensor {ti} ({it.name})")
        arr32 = np.frombuffer(bytes(buf.data), dtype="<f2").astype(np.float32)
        out_elems = int(np.prod(ot.shape)) if ot.shape else 1
        if arr32.size != out_elems:
            raise RuntimeError(f"dequant size mismatch: {arr32.size} vs {out_elems} for {ot.name}")
        nb = fbu.BufferT()
        nb.offset = 0
        nb.size = 0
        nb.data = arr32.tobytes()
        new_buf_idx = len(m.buffers)
        m.buffers.append(nb)
        ot.buffer = new_buf_idx
        ot.type = FLOAT32
        ot.hasRank = True
        dead.add(ti)
        dead_buffers.add(it.buffer)
        removed += 1
    return removed


def move_add_before_gates(ops, names):
    """Match the upstream verified op order: CONV -> ADD -> LOGISTIC -> SUB."""
    changed = True
    while changed:
        changed = False
        for i in range(len(ops) - 2):
            if (names[ops[i].opcodeIndex] == "LOGISTIC"
                    and names[ops[i + 1].opcodeIndex] == "SUB"
                    and names[ops[i + 2].opcodeIndex] == "ADD"):
                add_op = ops[i + 2]
                produced_here = set(ops[i].outputs) | set(ops[i + 1].outputs)
                if not (set(x for x in add_op.inputs if x >= 0) & produced_here):
                    ops = ops[:i] + [add_op] + ops[i:i + 2] + ops[i + 3:]
                    changed = True
                    break
    return ops


def rewrite_pixel_shuffle(m, sg, names, dead, dead_buffers):
    reshape_code = names.index("RESHAPE")
    transpose_code = names.index("TRANSPOSE")
    ops = sg.operators

    def op_name(op):
        return names[op.opcodeIndex]

    r0_list = [i for i, op in enumerate(ops)
               if op_name(op) == "RESHAPE" and len(sg.tensors[op.outputs[0]].shape) > 4]
    if len(r0_list) != 1:
        raise RuntimeError(f"expected exactly one rank>4 pixel-shuffle RESHAPE, found {r0_list}")
    start = r0_list[0]
    o0 = ops[start]
    r1_tensor = o0.outputs[0]
    t1_list = [i for i, op in enumerate(ops)
               if op_name(op) == "TRANSPOSE" and op.inputs[0] == r1_tensor]
    if len(t1_list) != 1:
        raise RuntimeError(f"expected exactly one rank>4 TRANSPOSE after tensor {r1_tensor}, found {t1_list}")
    t_idx = t1_list[0]
    o1 = ops[t_idx]
    r2_tensor = o1.outputs[0]
    r2_list = [i for i, op in enumerate(ops)
               if op_name(op) == "RESHAPE" and op.inputs[0] == r2_tensor
               and len(sg.tensors[op.outputs[0]].shape) <= 4]
    if len(r2_list) != 1:
        raise RuntimeError(f"expected exactly one rank-4 RESHAPE after tensor {r2_tensor}, found {r2_list}")
    r2_idx = r2_list[0]
    o2 = ops[r2_idx]

    r1 = sg.tensors[r1_tensor]
    r2 = sg.tensors[r2_tensor]
    out_t = sg.tensors[o2.outputs[0]]
    if len(r1.shape) != 6 or len(r2.shape) != 6:
        raise RuntimeError("unexpected rank-6 shapes")
    perm_buf = bytes(m.buffers[sg.tensors[o1.inputs[1]].buffer].data)
    perm = list(np.frombuffer(perm_buf, dtype="<i4"))
    if perm != [0, 1, 4, 2, 5, 3]:
        raise RuntimeError(f"unexpected 6D transpose perm {perm}")
    H, W, c, a, b = r1.shape[1:6]
    if r1.shape[0] != 1 or r2.shape != [1, H, a, W, b, c]:
        raise RuntimeError(f"unexpected transpose output shape {r2.shape}")
    if out_t.shape != [1, H * a, W * b, c]:
        raise RuntimeError(f"unexpected pixel-shuffle output shape {out_t.shape}")
    if c * a * b != r1.shape[3] * r1.shape[4] * r1.shape[5]:
        raise RuntimeError("unexpected channel factors")
    x_idx = o0.inputs[0]

    # Detect a clamp tail directly on the pixel-shuffle output (SPAN):
    # old chain ends -> MINIMUM(out, slide_const) -> RELU -> graph output.
    # Move MINIMUM/RELU into the pixel-shuffle chain (upstream verified layout)
    # and insert an identity MUL(1.0) before them so the graph topology matches
    # the upstream span model (TRANSPOSE -> MUL -> MIN -> RELU -> RESHAPE...).
    d_tensor = o2.outputs[0]
    min_idx = None
    relu_idx = None
    clip_const = None
    final_output = d_tensor
    for i, op in enumerate(ops):
        if op_name(op) == "MINIMUM" and op.inputs and op.inputs[0] == d_tensor:
            min_idx = i
            break
    if min_idx is not None:
        min_out = ops[min_idx].outputs[0]
        for i, op in enumerate(ops):
            if (op_name(op) == "RELU" and op.inputs and op.inputs[0] == min_out
                    and op.outputs and op.outputs[0] in sg.outputs):
                relu_idx = i
                break
        if relu_idx is None:
            min_idx = None
    if min_idx is not None:
        clip_const = ops[min_idx].inputs[1]
        final_output = ops[relu_idx].outputs[0]

    dead.add(o0.outputs[0])
    dead.add(o1.outputs[0])
    if min_idx is not None:
        dead.add(d_tensor)
        dead.add(ops[min_idx].outputs[0])
    old_consts = [o0.inputs[1], o1.inputs[1], o2.inputs[1]]
    for const_idx in old_consts:
        uses = sum(1 for op in ops if const_idx in op.inputs)
        if uses != 1:
            raise RuntimeError(f"pixel-shuffle constant tensor {const_idx} used {uses} times")
        dead.add(const_idx)
        dead_buffers.add(sg.tensors[const_idx].buffer)

    replaced = {start, t_idx, r2_idx}
    if min_idx is not None:
        replaced.add(min_idx)
        replaced.add(relu_idx)

    base = len(sg.tensors)
    extra = []

    def add_extra(t):
        extra.append(t)
        return base + len(extra) - 1

    c_perm1 = add_extra(make_constant_i32([0, 3, 1, 2], "mtk_ps_perm_nhwc_to_nchw", m.buffers))
    c_shape1 = add_extra(make_constant_i32([c * a, b, H, W], "mtk_ps_shape_split_ab", m.buffers))
    c_perm2 = add_extra(make_constant_i32([0, 2, 3, 1], "mtk_ps_perm_2", m.buffers))
    c_shape2 = add_extra(make_constant_i32([c, a, H, W * b], "mtk_ps_shape_split_ca", m.buffers))
    c_perm3 = add_extra(make_constant_i32([0, 2, 1, 3], "mtk_ps_perm_3", m.buffers))
    c_shape3 = add_extra(make_constant_i32([1, c, H * a, W * b], "mtk_ps_shape_nchw_out", m.buffers))

    t1 = add_extra(make_tensor("mtk_ps_nchw", [1, c * a * b, H, W], FLOAT32, 0))
    r1n = add_extra(make_tensor("mtk_ps_split_ab", [c * a, b, H, W], FLOAT32, 0))
    t2 = add_extra(make_tensor("mtk_ps_ab_row", [c * a, H, W, b], FLOAT32, 0))

    if min_idx is not None:
        mul_code = names.index("MUL")
        min_code = names.index("MINIMUM")
        relu_code = names.index("RELU")
        mul_tpl = next(op for op in ops if op_name(op) == "MUL")
        min_tpl = ops[min_idx]
        relu_tpl = ops[relu_idx]
        c_one = add_extra(make_constant_f32_scalar(1.0, "mtk_identity_mul_1", m.buffers))
        m1 = add_extra(make_tensor("mtk_ps_mul_id", [c * a, H, W, b], FLOAT32, 0))
        m2 = add_extra(make_tensor("mtk_ps_clamped_min", [c * a, H, W, b], FLOAT32, 0))
        r2n = add_extra(make_tensor("mtk_ps_clamped", [c * a, H, W, b], FLOAT32, 0))
        t3 = add_extra(make_tensor("mtk_ps_shift_a", [c, a, H, W * b], FLOAT32, 0))
        t4 = add_extra(make_tensor("mtk_ps_shift_h", [c, H, a, W * b], FLOAT32, 0))
        t5 = add_extra(make_tensor("mtk_ps_out_nchw", [1, c, H * a, W * b], FLOAT32, 0))
        new_ops = [
            make_op(transpose_code, [x_idx, c_perm1], [t1]),
            make_op(reshape_code, [t1, c_shape1], [r1n]),
            make_op(transpose_code, [r1n, c_perm2], [t2]),
            make_op(mul_code, [t2, c_one], [m1], template=mul_tpl),
            make_op(min_code, [m1, clip_const], [m2], template=min_tpl),
            make_op(relu_code, [m2], [r2n], template=relu_tpl),
            make_op(reshape_code, [r2n, c_shape2], [t3]),
            make_op(transpose_code, [t3, c_perm3], [t4]),
            make_op(reshape_code, [t4, c_shape3], [t5]),
            make_op(transpose_code, [t5, c_perm2], [final_output]),
        ]
    else:
        r2n = add_extra(make_tensor("mtk_ps_split_ca", [c, a, H, W * b], FLOAT32, 0))
        t3 = add_extra(make_tensor("mtk_ps_shift_a", [c, H, a, W * b], FLOAT32, 0))
        r3n = add_extra(make_tensor("mtk_ps_out_nchw", [1, c, H * a, W * b], FLOAT32, 0))
        new_ops = [
            make_op(transpose_code, [x_idx, c_perm1], [t1]),
            make_op(reshape_code, [t1, c_shape1], [r1n]),
            make_op(transpose_code, [r1n, c_perm2], [t2]),
            make_op(reshape_code, [t2, c_shape2], [r2n]),
            make_op(transpose_code, [r2n, c_perm3], [t3]),
            make_op(reshape_code, [t3, c_shape3], [r3n]),
            make_op(transpose_code, [r3n, c_perm2], [final_output]),
        ]
    return start, replaced, new_ops, extra


def fix_model(in_path, out_path):
    m = fbu.read_model(in_path)
    sg = m.subgraphs[0]
    if len(m.subgraphs) != 1:
        raise RuntimeError("expected a single subgraph")
    names = [fbu.opcode_to_name(m, i) for i in range(len(m.operatorCodes))]

    old_len = len(sg.tensors)
    dead = set()
    dead_buffers = set()
    folded = fold_dequantize(m, sg, names, dead, dead_buffers)
    start, replaced, new_ps_ops, extra = rewrite_pixel_shuffle(m, sg, names, dead, dead_buffers)

    new_ops = []
    for i, op in enumerate(sg.operators):
        if names[op.opcodeIndex] == "DEQUANTIZE":
            continue
        if i == start:
            new_ops.extend(new_ps_ops)
            continue
        if i in replaced:
            continue
        new_ops.append(op)
    new_ops = move_add_before_gates(new_ops, names)

    # Drop unused operator codes (DEQUANTIZE) and remap opcodeIndex.
    used_codes = sorted({op.opcodeIndex for op in new_ops})
    code_map = {old: new for new, old in enumerate(used_codes)}
    m.operatorCodes = [m.operatorCodes[i] for i in used_codes]
    for op in new_ops:
        op.opcodeIndex = code_map[op.opcodeIndex]

    new_tensors = [t for idx, t in enumerate(sg.tensors) if idx not in dead]
    kept_count = len(new_tensors)
    new_tensors.extend(extra)
    old_to_new = {}
    p = 0
    for idx in range(old_len):
        if idx not in dead:
            old_to_new[idx] = p
            p += 1

    def map_idx(idx):
        if idx is None or idx < 0:
            return idx
        if idx < old_len:
            if idx not in old_to_new:
                raise RuntimeError(f"reference to removed tensor {idx}")
            return old_to_new[idx]
        return kept_count + (idx - old_len)

    for op in new_ops:
        op.inputs = [map_idx(x) for x in op.inputs]
        op.outputs = [map_idx(x) for x in op.outputs]
        if getattr(op, "intermediates", None):
            op.intermediates = [map_idx(x) for x in op.intermediates]
    sg.tensors = new_tensors
    sg.operators = new_ops
    sg.inputs = [map_idx(x) for x in sg.inputs]
    sg.outputs = [map_idx(x) for x in sg.outputs]
    for sd in m.signatureDefs:
        for io in list(sd.inputs) + list(sd.outputs):
            io.tensorIndex = map_idx(int(io.tensorIndex))

    used_buffers = {t.buffer for t in new_tensors}
    meta_buffers = {int(md.buffer) for md in m.metadata if md.buffer is not None}
    cleared = 0
    for b_idx in sorted(dead_buffers):
        if b_idx in used_buffers or b_idx in meta_buffers:
            continue
        if m.buffers[b_idx].data is not None:
            m.buffers[b_idx].data = None
            m.buffers[b_idx].offset = 0
            m.buffers[b_idx].size = 0
            cleared += 1

    fbu.write_model(m, out_path)
    raw = open(out_path, "rb").read()
    compacted = fbu.read_model_from_bytearray(raw)
    fbu.write_model(compacted, out_path)
    return {"folded": folded, "cleared_buffers": cleared, "ops": len(new_ops), "tensors": len(new_tensors)}


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print("usage: fix_mediatek_tflite.py <in_dir> <out_dir>")
        sys.exit(2)
    in_dir, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    for name in ("span-nomosuni-x2.tflite", "w2xex-photo-small-x2.tflite"):
        src = os.path.join(in_dir, name)
        dst = os.path.join(out_dir, name)
        info = fix_model(src, dst)
        print(name, info, "bytes", os.path.getsize(dst))
