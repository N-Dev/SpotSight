# SpotSight

Point the camera at anything and SpotSight says what it is. An Android app that does all of it on the phone:
no picture is uploaded, and it works with no signal. The only thing it asks the internet is whether there's a
newer version, once a day, which you can turn off.

**Install:** open <https://github.com/N-Dev/SpotSight/releases/latest/download/SpotSight.apk> on the phone,
allow your browser to install unknown apps when Android asks (once), and tap Install. New versions install
over the old one. Android 8 or later, 64-bit. It's a big download (about 135 MB), as the AI is in it.

## What it does

- **All:** boxes and names on everything in view, followed as it moves. Tap one to freeze the picture and
  see what else it might be. Tap anywhere else to ask about that spot.
- **Aim:** fill the square with one thing and see the likeliest names for it, from about 12,000.
- **Photos:** the photo button, or *Share → SpotSight* from the gallery.
- **Kept:** nothing is saved until you tap Keep. Then its picture, name and date are, on the phone only.

### Choosing what to spot

The **Choose** tab has everything in menus: Vehicles, Animals, Around the house and so on, each opening into what's in
it. Tick a whole group, or go in and tick single things; "Only these" drops everything else. Everything is
ticked to begin with.

Some menus also have **Look closer** ticks. Each of these runs another AI model, so they start off:

| Tick | What it adds |
|---|---|
| Number plates | Reads the plate of each car, van, bus and motorbike (Irish, UK and European) |
| Dog breeds | "Border collie" instead of "Dog" |
| Bird species | "Chaffinch" instead of "Bird" |
| Plants and wildlife | The species of a plant, fungus, insect or animal, in Aim |
| Exact kinds | "Espresso", "Hatchback", "Office chair" |

### What it won't do

- **People are only ever "Person".** It has no face recognition and never looks closer at anyone.
- **Plates are only read if you tick them.**
- **It doesn't say what's safe to eat.** A name for a plant or mushroom is a suggestion. Never eat, pick or
  treat something because of it.

It always gives its best guess with how sure it is. [How often it's right](models/README.md#how-good-they-are)
was measured: 86% for species, 72% for dog breeds, and 63% for "what is this?" out of 12,000 things. Those
are for clear photos, so expect less from a shaky one.

## How it's built

```
android/core   plain Kotlin: the menus, finding and following things, naming them, reading plates
android/app    the Android app: camera (CameraX), ONNX Runtime, screens (Jetpack Compose), storage (SQLite)
models/        the AI models, where they came from, and how good they are
tools/         makes the models and their lists of names from the published ones
tests/assets/  the test pictures
```

Build it with JDK 17 and the Android SDK: `cd android && ./gradlew :core:test :app:assembleRelease`. More, with
how it's tested and signed, is in [android/README.md](android/README.md).
