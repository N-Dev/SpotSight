# The AI models

All of them run on the phone. The build copies them into the app from here.

| File | What it does | Where it's from | Licence |
|---|---|---|---|
| `things-tiny.onnx`, `things-nano.onnx` | Finds the 80 ordinary things (COCO's) and where they are, in a 416 px picture | [YOLOX](https://github.com/Megvii-BaseDetection/YOLOX) tiny and nano | Apache 2.0 (`LICENSE-YOLOX.txt`) |
| `general.onnx` | Names a picture from 11,821 kinds of thing: exact kinds, dog breeds, and Aim | [timm/mobilenetv4_conv_medium.e250_r384_in12k](https://huggingface.co/timm/mobilenetv4_conv_medium.e250_r384_in12k), trained on ImageNet-12k | Apache 2.0 |
| `nature.onnx` | Names 10,000 species: plants, birds, insects, fungi and other animals | [birder-project/hieradet_d_small_dino-v2-inat21](https://huggingface.co/birder-project/hieradet_d_small_dino-v2-inat21) (256 px), trained on iNaturalist 2021 | Apache 2.0 |
| `plate-detector-384.onnx` | Finds a number plate on a vehicle | [open-image-models](https://github.com/ankandrew/open-image-models) | MIT (`LICENSE-PLATES.txt`) |
| `plate-ocr-fast.onnx`, `plate-ocr-accurate.onnx`, `ocr.json` | Reads the plate, live and from a photo | [fast-plate-ocr](https://github.com/ankandrew/fast-plate-ocr) | MIT (`LICENSE-PLATES.txt`) |
| `general.tsv`, `nature.tsv` | What each answer is called | [WordNet 3.0](https://wordnet.princeton.edu/) and iNaturalist 2021's list | WordNet's (`LICENSE-WORDNET.txt`) |

ImageNet's and iNaturalist's pictures are for non-commercial use. The two namers were trained on them, so
think twice before selling anything made with these.

## How good they are

`general` and `nature` are the published weights made four times smaller (8-bit) with `tools/export.py`.
Measured on the datasets' own validation pictures, leaving out the ones used for the shrinking, with each
picture prepared nearly as the app does it:

| | Published weights | In the app |
|---|---|---|
| `nature`: right species first (1,500 pictures, one per species) | 86.4% | **86.3%** |
| `nature`: right species in the first five | 96.3% | **96.4%** |
| `general`: right kind first, out of ImageNet's usual 1,000 (1,500 pictures) | 77.7% | **76.9%** |
| `general`: in the first five | 94.3% | **93.5%** |

What the app does with `general`, on 900 or fewer of the same pictures:

- **What is this?** out of all 11,821 answers: the first name is right 63% of the time (a wider word for it,
  like "bird" for a robin, counts as right) and one of the first few is 77% of the time. The percentages mean
  what they say: names given over 75% were right 91% of the time, and those under 25% a quarter of the time.
- **Dog breeds**, given that it's a dog (222 pictures): the right breed is first 72% of the time and in the
  first three 91% of the time.
- **Living or not**, which decides whether `nature` is asked at all: 97% of living things are noticed, and 5%
  of other things are mistaken for living ones.

These are tidy photos, mostly of one thing. A small, blurred or half-hidden thing on a live camera does worse.
`nature` knows best what people send to iNaturalist, much of which is North American.

## Names

`tools/labels.py` writes the two `.tsv` files. All 900-odd of WordNet's words for people are the one word
"Person", colours and events are left out, everyday things have the names they have here (tap, tram,
courgette), and each answer knows the everyday word it's a kind of, so that votes split between river otter,
Eurasian otter and otter add up to "otter".

## Tried and left out

- **Make and model of cars.** No small model with a usable licence was found that was worth testing.
- `birder-project/regnet_y_1_6g_eu-common` (707 European birds) and PlantNet's `mobilenetv4-conv-s-plantclef2024`
  (7,806 plants): `nature` already covers both.
