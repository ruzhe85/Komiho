#!/usr/bin/env python3
"""Convert Komiho's QNN source ONNX models to MediaTek-standard FP32 TFLite models.

Output contract enforced by litert_backend.cpp:
- fixed input [1, 256, 256, 3] / output [1, 512, 512, 3], FLOAT32 NHWC
- FP32 constant weights (no float16, no DEQUANTIZE)
- every tensor has rank <= 4 and has_rank=True (pixel-shuffle rewritten via fix_mediatek_tflite)
- only operators in fix_mediatek_tflite.ALLOWED_OPS

Real-CUGAN denoise3x weights are taken from upstream ncnn model assets because the local
QNN export realcugan-pro-x2-denoise3x.onnx was found to contain SE denoise3x weights.
Real-CUGAN's internal reflect Pad is lowered as constant PAD (MIRROR_PAD is not supported
by the MTK compiler plugin; this matches upstream's MTK substitution).

Usage:
    python scripts/convert_mediatek_tflite.py \
        --onnx-dir /path/to/qnn_work \
        --realesrgan-onnx /path/to/realesrgan-general-x4v3-x2.onnx \
        --ncnn-assets /path/to/mihon_img_upscale/app/src/main/assets \
        --output-dir build/mediatek-tflite
"""
import argparse
import json
import math
import os
import struct
from pathlib import Path

os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "3")

import numpy as np
import onnx
from onnx import numpy_helper
from onnxsim import simplify

import fix_mediatek_tflite as fix

MODEL_SPECS = [
    ("w2xex-omni-smallv2-x2", "W2xEX Omni Small (MTK)", 18, "omni-smallv2-x2.onnx", False),
    ("w2xex-omni-turbo-v15-x2", "W2xEX Omni Turbo (MTK)", 10, "omni-turbo-v15-x2.onnx", False),
    ("universal-fast-v2", "W2xEX Universal Fast (MTK)", 18, "universal-fast-v2.onnx", False),
    ("realesrgan-general-x4v3-x2", "Real-ESRGAN (MTK)", 35, "realesrgan-general-x4v3-x2.onnx", False),
    ("realcugan-pro-x2-denoise3x", "Real-CUGAN Pro Denoise3x (MTK)", 20, None, True),
    ("realcugan-se-x2-denoise3x", "Real-CUGAN SE Denoise3x (MTK)", 20, None, True),
]


def build_cugan_onnx_from_ncnn(base_onnx, param_path, bin_path, out_path):
    """Replace ONNX initializers with ncnn FP16 weights + FP32 biases (upstream export_models.py layout)."""
    lines = Path(param_path).read_bytes().decode("utf-8-sig").splitlines()[2:]
    layers = []
    for line in lines:
        fields = line.split()
        if not fields or fields[0] not in ("Convolution", "Deconvolution", "InnerProduct"):
            continue
        start = 4 + int(fields[2]) + int(fields[3])
        params = {int(k): v for f in fields[start:] if "=" in f for k, v in (f.split("=", 1),)}
        wkey = 2 if fields[0] == "InnerProduct" else 6
        bkey = 1 if fields[0] == "InnerProduct" else 5
        layers.append((fields[0], int(params[wkey]), int(params.get(bkey, "0"))))

    model = onnx.load(str(base_onnx))
    inits = list(model.graph.initializer)
    assert len(inits) == len(layers) * 2, (len(inits), len(layers))
    loaded = []
    with open(bin_path, "rb") as stream:
        for idx, (layer_type, weight_count, has_bias) in enumerate(layers):
            w_init, b_init = inits[idx * 2], inits[idx * 2 + 1]
            w_shape, b_shape = tuple(w_init.dims), tuple(b_init.dims)
            assert has_bias and int(np.prod(w_shape)) == weight_count, (idx, w_shape, weight_count)
            tag = struct.unpack("<I", stream.read(4))[0]
            assert tag == 0x01306B47, (idx, hex(tag))
            w = np.frombuffer(stream.read(weight_count * 2), dtype="<f2").astype(np.float32)
            if layer_type == "Deconvolution":
                w = w.reshape(w_shape[1], w_shape[0], *w_shape[2:]).transpose(1, 0, 2, 3)
            else:
                w = w.reshape(w_shape)
            b = np.frombuffer(stream.read(int(np.prod(b_shape)) * 4), dtype="<f4").copy()
            loaded.append(numpy_helper.from_array(w.copy(), name=w_init.name))
            loaded.append(numpy_helper.from_array(b.reshape(b_shape), name=b_init.name))
        assert stream.read(1) == b"", "trailing ncnn data"
    del model.graph.initializer[:]
    model.graph.initializer.extend(loaded)
    onnx.checker.check_model(model)
    onnx.save(model, str(out_path))
    return out_path


def convert_onnx_to_tflite(source, target, pad_constant=False):
    import tensorflow as tf

    graph, okay = simplify(onnx.load(source))
    assert okay, "onnxsim simplify failed"
    if pad_constant:
        for node in graph.graph.node:
            if node.op_type == "Pad":
                for a in node.attribute:
                    if a.name == "mode":
                        a.s = b"constant"
    constants = {v.name: numpy_helper.to_array(v) for v in graph.graph.initializer}
    nodes = list(graph.graph.node)
    axis = {0: 0, 1: 3, 2: 1, 3: 2, -1: 2, -2: 1, -3: 3, -4: 0}

    class Module(tf.Module):
        @tf.function(input_signature=[tf.TensorSpec([1, 256, 256, 3], tf.float32, name="input")])
        def infer(self, image):
            values = {graph.graph.input[0].name: image}

            def value(name):
                if name in values:
                    return values[name]
                array = constants[name]
                if array.ndim == 4:
                    array = array.transpose(0, 2, 3, 1)
                return tf.constant(array)

            for node in nodes:
                attrs = {a.name: onnx.helper.get_attribute_value(a) for a in node.attribute}
                op = node.op_type
                x = value(node.input[0])
                if op in ("Conv", "ConvTranspose"):
                    assert attrs.get("group", 1) == 1, (node.name, attrs)
                    assert attrs.get("auto_pad", b"NOTSET") in (b"NOTSET", b""), (node.name, attrs)
                    stride = attrs.get("strides", [1, 1])
                    dilate = attrs.get("dilations", [1, 1])
                    pads = attrs.get("pads", [0, 0, 0, 0])
                    weights = constants[node.input[1]]
                    if op == "Conv":
                        x = tf.pad(x, [[0, 0], [pads[0], pads[2]], [pads[1], pads[3]], [0, 0]])
                        y = tf.nn.conv2d(x, tf.constant(weights.transpose(2, 3, 1, 0)),
                                         strides=[1, *stride, 1], padding="VALID", dilations=[1, *dilate, 1])
                    else:
                        assert dilate == [1, 1], (node.name, attrs)
                        extra = attrs.get("output_padding", [0, 0])
                        n, h, w, _ = x.shape.as_list()
                        oh = (h - 1) * stride[0] + weights.shape[2] + extra[0]
                        ow = (w - 1) * stride[1] + weights.shape[3] + extra[1]
                        y = tf.nn.conv2d_transpose(x, tf.constant(weights.transpose(2, 3, 1, 0)),
                                                   [n, oh, ow, weights.shape[1]],
                                                   strides=[1, *stride, 1], padding="VALID")
                        y = y[:, pads[0]:oh - pads[2], pads[1]:ow - pads[3], :]
                    if len(node.input) > 2 and node.input[2]:
                        y = tf.nn.bias_add(y, tf.constant(constants[node.input[2]]))
                elif op == "Pad":
                    p = constants[node.input[1]].tolist()
                    mode = attrs.get("mode", b"constant").decode().upper()
                    assert mode in ("CONSTANT", "REFLECT") and len(p) == 8, (node.name, mode, p)
                    y = tf.pad(x, [[p[0], p[4]], [p[2], p[6]], [p[3], p[7]], [p[1], p[5]]], mode=mode)
                elif op == "Slice":
                    starts, ends = (constants[name].tolist() for name in node.input[1:3])
                    axes = constants[node.input[3]].tolist() if len(node.input) > 3 else list(range(len(starts)))
                    steps = constants[node.input[4]].tolist() if len(node.input) > 4 else [1] * len(starts)
                    slices = [slice(None)] * 4
                    for start, end, a, step in zip(starts, ends, axes, steps):
                        slices[axis[a]] = slice(start, end, step)
                    y = x[tuple(slices)]
                elif op == "ReduceMean":
                    axes = constants[node.input[1]].tolist() if len(node.input) > 1 else attrs["axes"]
                    y = tf.reduce_mean(x, [axis[a] for a in axes], keepdims=bool(attrs.get("keepdims", 1)))
                elif op == "LeakyRelu":
                    y = tf.nn.leaky_relu(x, alpha=attrs.get("alpha", 0.01))
                elif op == "PRelu":
                    slope = tf.constant(constants[node.input[1]].reshape(1, 1, 1, -1))
                    y = tf.maximum(x, 0) + slope * tf.minimum(x, 0)
                elif op == "Relu":
                    y = tf.nn.relu(x)
                elif op == "Sigmoid":
                    y = tf.nn.sigmoid(x)
                elif op in ("Add", "Mul", "Sub"):
                    other = value(node.input[1])
                    y = x + other if op == "Add" else x * other if op == "Mul" else x - other
                elif op == "Concat":
                    y = tf.concat([value(name) for name in node.input], axis=axis[attrs["axis"]])
                elif op == "Clip":
                    low = float(constants[node.input[1]]) if len(node.input) > 1 and node.input[1] else attrs.get("min", -np.inf)
                    high = float(constants[node.input[2]]) if len(node.input) > 2 and node.input[2] else attrs.get("max", np.inf)
                    y = tf.clip_by_value(x, low, high)
                elif op == "Resize":
                    if len(node.input) > 3 and node.input[3]:
                        size = constants[node.input[3]].astype(int).tolist()[2:4]
                    else:
                        scales = constants[node.input[2]]
                        size = [int(x.shape[1] * scales[2]), int(x.shape[2] * scales[3])]
                    mode = attrs.get("mode", b"nearest")
                    coordinate = attrs.get("coordinate_transformation_mode", b"half_pixel")
                    if mode == b"nearest":
                        assert coordinate == b"asymmetric" and attrs.get("nearest_mode", b"floor") == b"floor", (node.name, attrs)
                        y = tf.raw_ops.ResizeNearestNeighbor(images=x, size=size, align_corners=False, half_pixel_centers=False)
                    else:
                        assert mode == b"linear" and coordinate in (b"half_pixel", b"align_corners"), (node.name, attrs)
                        y = tf.raw_ops.ResizeBilinear(images=x, size=size, align_corners=coordinate == b"align_corners",
                                                     half_pixel_centers=coordinate == b"half_pixel")
                elif op == "AveragePool":
                    kernel = attrs.get("kernel_shape", [2, 2])
                    strides = attrs.get("strides", kernel)
                    pads = attrs.get("pads", [0, 0, 0, 0])
                    assert all(p == 0 for p in pads), (node.name, attrs)
                    assert attrs.get("ceil_mode", 0) == 0, (node.name, attrs)
                    y = tf.nn.avg_pool2d(x, ksize=kernel, strides=strides, padding="VALID")
                elif op == "DepthToSpace":
                    block = attrs["blocksize"]
                    if attrs.get("mode", b"DCR") == b"DCR":
                        y = tf.nn.depth_to_space(x, block)
                    else:
                        assert attrs["mode"] == b"CRD"
                        n, h, w, c = x.shape.as_list()
                        co = c // block ** 2
                        y = tf.reshape(x, [n, h, w, co, block, block])
                        y = tf.transpose(y, [0, 1, 4, 2, 5, 3])
                        y = tf.reshape(y, [n, h * block, w * block, co])
                else:
                    raise ValueError(f"Unsupported ONNX op: {op} in {node.name}")
                assert len(node.output) == 1, node.name
                values[node.output[0]] = y
            return {"output": values[graph.graph.output[0].name]}

    module = Module()
    converter = tf.lite.TFLiteConverter.from_concrete_functions([module.infer.get_concrete_function()], module)
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
    target = Path(target)
    target.write_bytes(converter.convert())
    return target


def save_constant_pad_onnx(src, dst):
    m = onnx.load(str(src))
    for n in m.graph.node:
        if n.op_type == "Pad":
            for a in n.attribute:
                if a.name == "mode":
                    a.s = b"constant"
    onnx.save(m, str(dst))
    return dst


def postprocess_and_validate(raw_path, out_path, onnx_src, pad_constant):
    import onnxruntime as ort
    from ai_edge_litert.interpreter import Interpreter
    import ai_edge_litert.tools.flatbuffer_utils as fbu

    m = fbu.read_model(raw_path)
    sg = m.subgraphs[0]
    names = [fbu.opcode_to_name(m, i) for i in range(len(m.operatorCodes))]
    has_rank6 = any(
        names[op.opcodeIndex] == "RESHAPE" and len(sg.tensors[op.outputs[0]].shape) > 4
        for op in sg.operators
    )
    if has_rank6:
        fix.fix_model(raw_path, out_path)
    else:
        Path(out_path).write_bytes(Path(raw_path).read_bytes())

    m = fbu.read_model(out_path)
    sg = m.subgraphs[0]
    names = [fbu.opcode_to_name(m, i) for i in range(len(m.operatorCodes))]
    op_types = set()
    for op in sg.operators:
        name = names[op.opcodeIndex]
        assert name in fix.ALLOWED_OPS, f"disallowed op {name} in {out_path}"
        assert name != "DEQUANTIZE", f"DEQUANTIZE in {out_path}"
        op_types.add(name)
        if name in ("CONV_2D", "TRANSPOSE_CONV"):
            wt = sg.tensors[op.inputs[1]]
            data = m.buffers[wt.buffer].data if wt.buffer is not None else None
            assert wt.type == 0 and data is not None and len(data) > 0, f"non-constant weight in {out_path}"
    for t in sg.tensors:
        if t.shape is not None:
            assert len(t.shape) <= 4 and t.hasRank, f"bad tensor rank/has_rank: {t.name} {t.shape}"

    interp = Interpreter(model_path=str(out_path), num_threads=4)
    interp.allocate_tensors()
    inp, out = interp.get_input_details()[0], interp.get_output_details()[0]
    assert inp["shape"].tolist() == [1, 256, 256, 3] and out["shape"].tolist() == [1, 512, 512, 3]
    assert inp["dtype"] == np.float32 and out["dtype"] == np.float32

    ref_onnx = str(onnx_src)
    if pad_constant:
        ref_onnx = str(save_constant_pad_onnx(onnx_src, str(out_path) + ".ref.onnx"))
    sess = ort.InferenceSession(ref_onnx, providers=["CPUExecutionProvider"])
    x_nchw = np.random.default_rng(0).random((1, 3, 256, 256), dtype=np.float32)
    interp.set_tensor(inp["index"], x_nchw.transpose(0, 2, 3, 1).copy())
    interp.invoke()
    got = interp.get_tensor(out["index"])[0]
    exp = sess.run(None, {sess.get_inputs()[0].name: x_nchw})[0].transpose(0, 2, 3, 1)
    mae = float(np.abs(got - exp).mean())
    mse = float(np.mean((got.astype(np.float64) - exp) ** 2))
    psnr = -10 * math.log10(max(mse, 1e-16))
    assert mae < 1e-4 and psnr > 60, f"{out_path}: MAE={mae} PSNR={psnr}"
    Path(str(out_path) + ".ref.onnx").unlink(missing_ok=True)
    return {"bytes": Path(out_path).stat().st_size, "ops": sorted(op_types), "cpu_mae": mae, "cpu_psnr_db": round(psnr, 2)}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--onnx-dir", type=Path, required=True, help="Directory with Komiho QNN source ONNX files")
    ap.add_argument("--realesrgan-onnx", type=Path, help="Override path to realesrgan-general-x4v3-x2.onnx")
    ap.add_argument("--ncnn-assets", type=Path, required=True, help="Upstream app/src/main/assets containing realcugan-models and realcugan-pro-models")
    ap.add_argument("--output-dir", type=Path, required=True)
    args = ap.parse_args()

    out_dir = args.output_dir
    work = out_dir / "_work"
    out_dir.mkdir(parents=True, exist_ok=True)
    work.mkdir(parents=True, exist_ok=True)

    pro_param = args.ncnn_assets / "realcugan-pro-models" / "up2x-denoise3x.param"
    pro_bin = args.ncnn_assets / "realcugan-pro-models" / "up2x-denoise3x.bin"
    se_param = args.ncnn_assets / "realcugan-models" / "up2x-denoise3x.param"
    se_bin = args.ncnn_assets / "realcugan-models" / "up2x-denoise3x.bin"

    pro_onnx = build_cugan_onnx_from_ncnn(
        args.onnx_dir / "realcugan-pro-x2-conservative.onnx", pro_param, pro_bin, work / "pro-denoise3x.onnx"
    )
    se_onnx = build_cugan_onnx_from_ncnn(
        args.onnx_dir / "realcugan-se-x2-conservative.onnx", se_param, se_bin, work / "se-denoise3x.onnx"
    )

    registry_entries = []
    report = []
    for stem, label, padding, fname, pad_constant in MODEL_SPECS:
        if stem.startswith("realcugan-pro"):
            src = pro_onnx
        elif stem.startswith("realcugan-se"):
            src = se_onnx
        elif stem == "realesrgan-general-x4v3-x2" and args.realesrgan_onnx:
            src = args.realesrgan_onnx
        else:
            src = args.onnx_dir / fname
        raw = work / f"{stem}.raw.tflite"
        dst = out_dir / f"{stem}.tflite"
        convert_onnx_to_tflite(src, raw, pad_constant=pad_constant)
        info = postprocess_and_validate(raw, dst, src, pad_constant)
        info["stem"] = stem
        report.append(info)
        entry = {
            "id": f"mtk-{stem}", "stem": stem, "scale": 2, "padding": padding, "label": label,
        }
        for group_name in ("W2xEX", "Real-CUGAN"):
            if label.startswith(group_name + " "):
                entry["group"] = group_name
                break
        registry_entries.append(entry)
        print(f"{stem}: {info['bytes']} bytes, MAE={info['cpu_mae']:.2e}, PSNR={info['cpu_psnr_db']} dB, ops={info['ops']}", flush=True)

    (out_dir / "models-fragment.json").write_text(json.dumps(registry_entries, ensure_ascii=False, indent=2), encoding="utf-8")
    (out_dir / "validation.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
