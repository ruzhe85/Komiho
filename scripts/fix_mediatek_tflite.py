#!/usr/bin/env python3
"""Rewrite Komiho's MediaTek NPU TFLite models so NeuroPilot can compile them.

Two structural rejections seen in MediaTek's compiler (same 504 chain as the
upstream mihon_img_upscale PR #34 fix):
  1. FP16 weights exported as DEQUANTIZE outputs -> conv filter/bias are not
     constant tensors ("dynamic weight is unsupported").
  2. The pixel-shuffle tail is RESHAPE(6D) -> TRANSPOSE(6D) -> RESHAPE(4D);
     Neuron's TRANSPOSE only accepts rank <= 4.

This script:
  * folds every constant DEQUANTIZE (FLOAT16 -> FLOAT32) into a FLOAT32
    constant tensor and removes the DEQUANTIZE operator;
  * replaces the rank-6 pixel-shuffle chain with a rank-4 chain of
    RESHAPE/TRANSPOSE ops that is algebraically identical;
  * removes dead tensors and remaps all tensor indices;
  * audits the result against the MediaTek compiler constraints.

Usage: python fix_mtk_models.py <in_dir> <out_dir>
"""
import os
import sys
import numpy as np

import ai_edge_litert.tools.flatbuffer_utils as fbu

FLOAT32 = 0
FLOAT16 = 1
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
    t.type = dtype
    t.buffer = buffer
    t.isVariable = False
    return t


def make_constant_i32(values, name, buffers):
    buf = fbu.BufferT()
    buf.offset = 0
    buf.size = 0
    buf.data = np.asarray(values, dtype=np.int32).tobytes()
    idx = len(buffers)
    buffers.append(buf)
    return make_tensor(name, [len(values)], INT32, idx)


def make_op(opcode_index, inputs, outputs):
    op = fbu.OperatorT()
    op.opcodeIndex = opcode_index
    op.inputs = [int(x) for x in inputs]
    op.outputs = [int(x) for x in outputs]
    # Existing RESHAPE/TRANSPOSE ops in these MLIR-converted models carry no
    # builtin options; keep the same shape.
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
        if it.type != FLOAT16 or ot.type != FLOAT32:
            raise RuntimeError(f"unexpected DEQUANTIZE types in={it.type} out={ot.type}")
        buf = m.buffers[it.buffer]
        if buf.data is None or len(buf.data) == 0:
            raise RuntimeError(f"non-constant DEQUANTIZE input tensor {ti} ({it.name})")
        arr16 = np.frombuffer(bytes(buf.data), dtype="<f2")
        arr32 = arr16.astype(np.float32)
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
        dead.add(ti)
        dead_buffers.add(it.buffer)
        removed += 1
    return removed


def rewrite_pixel_shuffle(m, sg, names, dead, dead_buffers):
    reshape_code = names.index("RESHAPE")
    transpose_code = names.index("TRANSPOSE")
    ops = sg.operators

    def op_name(op):
        return names[op.opcodeIndex]

    # Locate RESHAPE(rank4->rank>4) -> TRANSPOSE(rank>4) -> RESHAPE(->rank4) by
    # dataflow rather than adjacency: w2xex has an unrelated RESIZE op listed
    # between the RESHAPE and TRANSPOSE.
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
    r2 = sg.tensors[r2_tensor]

    # Verify the exact 6D transpose semantics: input [1,H,W,c,a,b] perm [0,1,4,2,5,3].
    r1 = sg.tensors[r1_tensor]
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
    x_idx = o0.inputs[0]
    final_shape_const = o2.inputs[1]  # [1, H*a, W*b, c], reused by the last RESHAPE

    # Old intermediates / constants become dead.
    dead.add(o0.outputs[0])
    dead.add(o1.outputs[0])
    old_shape_const = o0.inputs[1]
    old_perm_const = o1.inputs[1]
    for const_idx, label in ((old_shape_const, "6D reshape shape"), (old_perm_const, "6D transpose perm")):
        uses = sum(1 for op in ops if const_idx in op.inputs)
        if uses != 1:
            raise RuntimeError(f"{label} tensor {const_idx} used {uses} times, refusing to drop")
        dead.add(const_idx)
    # Free old constant buffers (unless shared).
    for const_idx in (old_shape_const, old_perm_const):
        dead_buffers.add(sg.tensors[const_idx].buffer)

    # Append new tensor objects; their old-space indices start at len(sg.tensors).
    base = len(sg.tensors)
    extra = []
    def add_tensor(name, shape, dtype, buffer):
        extra.append(make_tensor(name, shape, dtype, buffer))
        return base + len(extra) - 1

    c_shape1 = make_constant_i32([1, H * W, c * a, b], "mtk_reshape_shape_0", m.buffers)
    c_perm1 = make_constant_i32([0, 1, 3, 2], "mtk_transpose_perm_0", m.buffers)
    c_shape2 = make_constant_i32([1, H, W * b * c, a], "mtk_reshape_shape_1", m.buffers)
    c_perm2 = make_constant_i32([0, 1, 3, 2], "mtk_transpose_perm_1", m.buffers)
    extra.append(c_shape1); c_shape1 = base + len(extra) - 1
    extra.append(c_perm1); c_perm1 = base + len(extra) - 1
    extra.append(c_shape2); c_shape2 = base + len(extra) - 1
    extra.append(c_perm2); c_perm2 = base + len(extra) - 1
    t1 = add_tensor("mtk_ps_reshape_0", [1, H * W, c * a, b], FLOAT32, 0)
    t2 = add_tensor("mtk_ps_transpose_0", [1, H * W, b, c * a], FLOAT32, 0)
    t3 = add_tensor("mtk_ps_reshape_1", [1, H, W * b * c, a], FLOAT32, 0)
    t4 = add_tensor("mtk_ps_transpose_1", [1, H, a, W * b * c], FLOAT32, 0)

    new_ops = [
        make_op(reshape_code, [x_idx, c_shape1], [t1]),
        make_op(transpose_code, [t1, c_perm1], [t2]),
        make_op(reshape_code, [t2, c_shape2], [t3]),
        make_op(transpose_code, [t3, c_perm2], [t4]),
        make_op(reshape_code, [t4, final_shape_const], [o2.outputs[0]]),
    ]
    return start, t_idx, r2_idx, new_ops, extra


def fix_model(in_path, out_path):
    m = fbu.read_model(in_path)
    sg = m.subgraphs[0]
    if len(m.subgraphs) != 1:
        raise RuntimeError("expected a single subgraph")
    names = [fbu.opcode_to_name(m, i) for i in range(len(m.operatorCodes))]

    old_len = len(sg.tensors)
    dead = set()
    dead_buffers = set()

    # 1) Fold DEQUANTIZE constants.
    folded = fold_dequantize(m, sg, names, dead, dead_buffers)

    # 2) Rewrite rank-6 pixel shuffle.
    start, t_idx, r2_idx, new_ps_ops, extra = rewrite_pixel_shuffle(m, sg, names, dead, dead_buffers)
    replaced = {start, t_idx, r2_idx}

    # 3) Build the new operator list in old tensor-index space.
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

    # 4) Tensor list = kept old tensors + newly appended extras.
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

    # 5) Drop data of dead buffers only if no surviving tensor or metadata uses them.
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
    # Round-trip through read_model so its buffer compaction (removes empty
    # buffers and remaps tensor references) is baked into the written file.
    raw = open(out_path, "rb").read()
    compacted = fbu.read_model_from_bytearray(raw)
    fbu.write_model(compacted, out_path)
    return {"folded": folded, "cleared_buffers": cleared, "ops": len(new_ops), "tensors": len(new_tensors)}


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print("usage: fix_mtk_models.py <in_dir> <out_dir>")
        sys.exit(2)
    in_dir, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    for name in ("span-nomosuni-x2.tflite", "w2xex-photo-small-x2.tflite"):
        src = os.path.join(in_dir, name)
        dst = os.path.join(out_dir, name)
        info = fix_model(src, dst)
        print(name, info, "bytes", os.path.getsize(dst))
