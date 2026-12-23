#!/usr/bin/env python3
"""Makes models/general.onnx and models/nature.onnx from the published weights, as 8-bit models.

    pip install torch timm birder onnx onnxruntime safetensors pillow
    python tools/export.py general --weights model.safetensors --pictures some/photos
    python tools/export.py nature --weights hieradet_d_small_dino-v2-inat21-256px.pt

general: timm/mobilenetv4_conv_medium.e250_r384_in12k (Hugging Face), 11,821 kinds of thing. Its layers are
         convolutions, which need to know the usual range of what goes through them: --pictures is a folder
         of a couple of hundred ordinary photos to learn that from.
nature:  birder-project/hieradet_d_small_dino-v2-inat21 (Hugging Face), 10,000 species. A transformer: its
         ranges are worked out as it runs, so it needs no pictures.
"""
import argparse
import json
import pathlib
import random
import tempfile

import numpy as np
import torch

ROOT = pathlib.Path(__file__).resolve().parent.parent / "models"
MEAN = {"general": [0.485, 0.456, 0.406], "nature": [0.5191, 0.5306, 0.4877]}
STD = {"general": [0.229, 0.224, 0.225], "nature": [0.2316, 0.2304, 0.2588]}
SIZE = {"general": 384, "nature": 256}


def load(name, weights):
    if name == "general":
        import timm
        from safetensors.torch import load_file

        net = timm.create_model("mobilenetv4_conv_medium", num_classes=11821)
        net.load_state_dict(load_file(weights))
    else:
        from birder.model_registry import registry

        net = registry.net_factory("hieradet_d_small", 10000, size=(256, 256))
        net.load_state_dict(torch.load(weights, map_location="cpu", weights_only=True)["state"])
    return net.eval()


def prepare(path, name):
    """The middle square of a photo, the way the app gives it to the model."""
    from PIL import Image

    im = Image.open(path).convert("RGB")
    s, n = min(im.size), SIZE[name]
    x, y = (im.width - s) // 2, (im.height - s) // 2
    im = im.crop((x, y, x + s, y + s)).resize((n, n), Image.BILINEAR)
    a = (np.asarray(im, np.float32) / 255 - np.array(MEAN[name], np.float32)) / np.array(STD[name], np.float32)
    return a.transpose(2, 0, 1)[None].astype(np.float32)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("model", choices=["general", "nature"])
    ap.add_argument("--weights", required=True)
    ap.add_argument("--pictures")
    args = ap.parse_args()
    name, n = args.model, SIZE[args.model]

    from onnxruntime.quantization import CalibrationDataReader, CalibrationMethod, QuantFormat, QuantType, quantize_dynamic, quantize_static
    from onnxruntime.quantization.shape_inference import quant_pre_process

    with tempfile.TemporaryDirectory() as tmp:
        full, ready = f"{tmp}/full.onnx", f"{tmp}/ready.onnx"
        torch.onnx.export(load(name, args.weights), (torch.randn(1, 3, n, n),), full, input_names=["image"], output_names=["scores"], opset_version=17, dynamo=False)
        quant_pre_process(full, ready, skip_symbolic_shape=True)
        out = str(ROOT / f"{name}.onnx")
        if name == "general":
            files = sorted(p for p in pathlib.Path(args.pictures).rglob("*") if p.suffix.lower() in (".jpg", ".jpeg", ".png"))
            random.seed(5)
            files = random.sample(files, min(80, len(files)))

            class Photos(CalibrationDataReader):
                it = iter([{"image": prepare(f, name)} for f in files])

                def get_next(self):
                    return next(self.it, None)

            quantize_static(
                ready, out, Photos(), quant_format=QuantFormat.QDQ, per_channel=True, activation_type=QuantType.QUInt8, weight_type=QuantType.QInt8,
                calibrate_method=CalibrationMethod.Percentile, extra_options={"CalibPercentile": 99.99},
            )
        else:
            quantize_dynamic(ready, out, weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul", "Gemm"], per_channel=True)
    (ROOT / f"{name}.json").write_text(json.dumps({"size": n, "mean": MEAN[name], "std": STD[name]}) + "\n")


if __name__ == "__main__":
    main()
