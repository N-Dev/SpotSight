#!/usr/bin/env python3
"""Writes models/general.tsv and models/nature.tsv: what each answer of the two namers is called.

    python tools/labels.py --wordnet dict --timm-info <timm>/data/_info --inat val.json

A line per answer, in the model's order: name, tab, detail, tab, groups, tab, parent. Groups are letters saying
what sort of thing it is, for the specialists to keep to:
    D dog breed   B bird   P plant   F fungus   I insect, spider or other arthropod   A other animal   V vehicle
The parent (general.tsv only) is the line of the everyday word this is a kind of ("river otter": "otter"), so
that votes split between near-identical answers can be added up. An answer with no name is never shown.

Needs wordfreq (pip install wordfreq), to know which words are everyday ones.

--wordnet    the "dict" folder of WordNet 3.0 (npm package WNdb 3.0.1 has it)
--timm-info  where timm keeps imagenet12k_synsets.txt
--inat       val.json of iNaturalist 2021, for the species' common names
"""
import argparse
import collections
import json
import pathlib
import re

from wordfreq import zipf_frequency

ROOT = pathlib.Path(__file__).resolve().parent.parent

# WordNet's first name for a thing isn't always what it's called here.
NAMES = {
    "n02930766": "Taxi", "n03325088": "Tap", "n03188531": "Nappy", "n02747177": "Bin", "n03255030": "Dumb-bell",
    "n04487081": "Trolleybus", "n02084071": "Dog", "n02121808": "Cat", "n02958343": "Car",
    "n04490091": "Lorry", "n03417042": "Bin lorry", "n04467665": "Articulated lorry", "n03345487": "Fire engine",
    "n03930630": "Pickup truck", "n03770679": "People carrier", "n02814533": "Estate car", "n04285008": "Sports car",
    "n03594945": "Jeep", "n03785016": "Moped", "n02106662": "German shepherd (Alsatian)",
    "n02110341": "Dalmatian", "n02087122": "Hunting dog", "n04254680": "Football", "n04554684": "Washing machine",
    "n03642806": "Laptop", "n02992529": "Mobile phone", "n04074963": "Remote control", "n04404412": "Television",
    "n03793489": "Computer mouse", "n07873807": "Pizza", "n04356056": "Sunglasses", "n03595614": "T-shirt",
    "n04370456": "Sweatshirt", "n02123045": "Tabby cat", "n02123159": "Tiger cat", "n02123394": "Persian cat",
    "n02123597": "Siamese cat", "n02124075": "Egyptian cat", "n02110185": "Siberian husky", "n03379051": "Football helmet",
    "n04026417": "Purse", "n02769748": "Backpack", "n04204347": "Shopping trolley",
    "n03891332": "Parking meter", "n04009552": "Projector", "n03271574": "Electric fan", "n04517823": "Vacuum cleaner",
    "n03079136": "Small car", "n04347119": "Small car", "n03498662": "Hatchback", "n03498781": "Hatchback", "n02407071": "Shorthorn",
    "n04201733": "Estate car", "n07933799": "Cup of tea", "n03078995": "Powder compact",
    "n01514668": "Cockerel", "n01792158": "Cockerel", "n02389346": "Donkey", "n02389559": "Donkey",
    "n03131574": "Cot", "n03133878": "Slow cooker", "n04335435": "Tram", "n03967562": "Plough", "n04252225": "Snow plough",
    "n07716358": "Courgette", "n03877472": "Pyjamas", "n03594734": "Jeans", "n02786058": "Plaster", "n02807133": "Swimming cap",
    "n02860847": "Bobsleigh", "n03445924": "Golf buggy", "n03425413": "Petrol pump", "n03483316": "Hairdryer",
    "n03529860": "Home cinema", "n03496892": "Combine harvester", "n03599486": "Rickshaw", "n03697007": "Sawmill",
    "n03710193": "Post box", "n03796401": "Removal van", "n03825788": "Baby bottle teat", "n03902125": "Pay phone",
    "n03950228": "Jug", "n03983396": "Fizzy drink bottle", "n04065272": "Camper van", "n04070727": "Fridge",
    "n04116512": "Eraser", "n04118776": "Ruler", "n04131690": "Salt shaker", "n04141076": "Saxophone", "n04344873": "Sofa bed",
    "n04355933": "Sunglasses", "n04367480": "Mop", "n15075141": "Toilet roll", "n04515003": "Upright piano",
    "n04553703": "Sink", "n04590129": "Window blind", "n04604644": "Split-rail fence", "n06359193": "Website",
    "n07684084": "Baguette", "n07875152": "Pie", "n12144580": "Sweetcorn", "n13133613": "Ear of corn", "n12620546": "Rose hip",
    "n12768682": "Conker", "n11879895": "Oilseed rape", "n09193705": "Mountain", "n07697537": "Hot dog",
    "n04037443": "Racing car", "n03895866": "Railway carriage", "n03393912": "Goods wagon", "n03673027": "Ocean liner",
    "n04069434": "Camera", "n02939185": "Cauldron", "n02966687": "Tool kit", "n03016953": "Chest of drawers",
    "n03297495": "Coffee machine", "n03127747": "Crash helmet", "n03791053": "Scooter", "n02892767": "Bra",
    "n03208938": "Disc brake", "n03240683": "Oil rig", "n03187595": "Telephone", "n03742115": "Bathroom cabinet",
    "n04019541": "Ice hockey puck", "n04049303": "Water butt", "n03691459": "Loudspeaker", "n04265275": "Heater",
    "n07714571": "Cabbage", "n07720875": "Pepper", "n03947888": "Pirate ship", "n04243546": "Slot machine",
    "n02835271": "Tandem", "n02892201": "Memorial plaque", "n03804744": "Nail", "n02708093": "Clock", "n03085013": "Keyboard",
    "n03207743": "Dishcloth", "n03786901": "Pestle and mortar", "n03938244": "Pillow", "n04264628": "Space bar",
    "n02783161": "Ballpoint pen", "n02817516": "Bearskin hat", "n03290653": "TV unit", "n04418357": "Theatre curtain",
    "n04443257": "Tobacco shop", "n04111531": "Rotisserie", "n04258138": "Solar dish", "n07565083": "Menu",
    "n07579787": "Plate of food", "n07768694": "Pomegranate", "n04476259": "Tray", "n03709823": "Post bag",
    "n03929660": "Plectrum", "n02794156": "Barometer", "n04376876": "Syringe", "n03776460": "Mobile home",
    "n04019101": "Public transport", "n07881800": "Drink", "n02834778": "Bicycle", "n03790512": "Motorbike", "n02924116": "Bus", "n03896233": "Train",
    "n02691156": "Aeroplane", "n04256520": "Sofa", "n03001627": "Chair", "n04379243": "Table", "n03211117": "Screen",
    "n04401088": "Telephone", "n02970849": "Trolley", "n03249342": "Chemist", "n03416489": "Garage", "n04105893": "Room",
}
# Dog breeds by the names people use for them...
BREEDS = {
    "Basset": "Basset hound", "Airedale": "Airedale terrier", "Cairn": "Cairn terrier", "Boston bull": "Boston terrier",
    "Scotch terrier": "Scottish terrier", "Lhasa": "Lhasa apso", "Clumber": "Clumber spaniel", "English springer": "English springer spaniel",
    "Cardigan": "Cardigan corgi", "Pembroke": "Pembroke corgi", "Chow": "Chow chow", "Leonberg": "Leonberger", "Griffon": "Brussels griffon",
    "Great Pyrenees": "Pyrenean mountain dog", "Pekinese": "Pekingese", "Maltese dog": "Maltese", "Sausage dog": "Dachshund", "Malamute": "Alaskan malamute",
    "Kelpie": "Australian kelpie", "Redbone": "Redbone coonhound", "Bluetick": "Bluetick coonhound", "Toy Manchester": "Toy Manchester terrier",
    "EntleBucher": "Entlebucher", "Malinois": "Belgian Malinois", "Staffordshire bullterrier": "Staffordshire bull terrier", "Cur": "Mongrel",
    "Eskimo dog": "Eskimo dog (husky)", "Bull mastiff": "Bullmastiff", "Silky terrier": "Australian silky terrier", "Collie": "Rough collie",
}
# ...and the kinds of dog that aren't breeds.
NOT_BREEDS = {"puppy", "pooch", "cur", "lapdog", "bird dog", "water dog", "housedog", "police dog", "toy terrier"}
# Colours, events, sports and the like: not things a camera can point at.
ABSTRACT, PHYSICAL = "n00002137", "n00001930"
# A parent has at most this many answers below it ("otter", not "animal"), and is at least this common a word.
MOST_BELOW, COMMON = 25, 3.0
# ...except these, which are wide but are what anyone would say.
WIDE = {
    "n02958343", "n02084071", "n02121620", "n04199027", "n02876657", "n01605630", "n01662784", "n02274259", "n01639765",  # car dog cat shoe bottle hawk turtle butterfly frog
    "n02164464", "n03057021", "n02883344", "n02686568", "n04202417", "n07609840", "n02773037", "n04379243", "n12102133",  # beetle coat box aircraft shop dessert bag table grass
    "n01674464", "n04194289", "n02858304", "n01846331", "n03544360", "n03467984", "n11545714", "n02374451", "n07891726",  # lizard ship boat duck house gun fern horse wine
    "n07679356", "n01726692", "n12041446", "n03800933", "n07707451", "n12992868", "n03405725", "n01503061", "n02512053",  # bread snake orchid instrument vegetable fungus furniture bird fish
    "n02159955", "n13104059", "n11669921", "n02913152", "n12582231", "n12268246", "n11608250", "n04105893", "n07881800",  # insect tree flower building palm oak pine room drink
}
# Not worth surprising anyone with.
NEVER = {"n02876084", "n03198500", "n03835197", "n02083672", "n04533199", "n05218119"}
# Animals, plants, fungi, food, fruit and other parts of plants.
NATURAL = {"n00015388", "n00017222", "n12992868", "n00021265", "n07555863", "n13085113", "n13087625"}
PERSON = {"n00007846", "n07942152"}


def wordnet(folder):
    """Every noun: its words, what it's a kind of, and its definition."""
    words, up, gloss = {}, {}, {}
    for line in open(pathlib.Path(folder) / "data.noun", encoding="latin-1"):
        if line.startswith("  "):
            continue
        body, _, g = line.partition(" | ")
        f = body.split()
        n = "n" + f[0]
        count = int(f[3], 16)
        words[n] = [f[4 + 2 * i].replace("_", " ") for i in range(count)]
        at = 4 + 2 * count
        ptrs = int(f[at])
        # "@" is "a kind of", "@i" is "an instance of".
        up[n] = ["n" + f[at + 2 + 4 * i] for i in range(ptrs) if f[at + 1 + 4 * i] in ("@", "@i") and f[at + 3 + 4 * i] == "n"]
        gloss[n] = g.strip()
    return words, up, gloss


def general(args):
    words, up, gloss = wordnet(args.wordnet)
    classes = [l.strip() for l in open(pathlib.Path(args.timm_info) / "imagenet12k_synsets.txt") if l.strip()]
    here = set(classes)
    everyday = set(open(pathlib.Path(args.timm_info) / "imagenet_synsets.txt").read().split())
    above = {}

    def ancestors(n):
        if n not in above:
            above[n] = {n}
            for u in up.get(n, []):
                above[n] |= ancestors(u)
        return above[n]

    parents = collections.Counter(a for c in classes for a in ancestors(c) if a != c and a in here)
    rows = []
    for c in classes:
        a = ancestors(c)
        if a & PERSON:
            # WordNet's words for people aren't for labelling anyone with: everyone is just a person.
            rows.append([c, "Person", "", "", ""])
            continue
        if c in NEVER or (ABSTRACT in a and PHYSICAL not in a and c not in everyday):
            rows.append([c, "", "", "", ""])
            continue
        g = ""
        if "n02084071" in a:
            # Breeds, not "hunting dog".
            g = "A" + ("D" if parents[c] == 0 and words[c][0].lower() not in NOT_BREEDS else "")
        elif "n01503061" in a:
            g = "B"
        elif "n01767661" in a:
            g = "I"
        elif "n00015388" in a:
            g = "A"
        elif "n12992868" in a:
            g = "F"
        elif "n00017222" in a:
            g = "P"
        elif "n04524313" in a:
            g = "V"
        name = NAMES.get(c) or words[c][0]
        if g.startswith("A") and "n02084071" in a:
            name = BREEDS.get(name[0].upper() + name[1:], name)
        name = name[0].upper() + name[1:]
        # The Latin name, for living things that have one listed.
        latin = next((w for w in words[c][1:] if re.fullmatch(r"[A-Z][a-z]+( [a-z]+){1,2}", w)), "") if g in ("B", "I", "A", "F", "P") else ""
        rows.append([c, name, latin, g, ""])
    line = {r[0]: i for i, r in enumerate(rows)}

    def parent(c):
        """The nearest everyday word above this one."""
        level, seen = up.get(c, []), set()
        while level:
            ok = [
                x for x in level if x in here and rows[line[x]][1] not in ("", "Person")
                and (x in WIDE or (parents[x] <= MOST_BELOW and max(zipf_frequency(w, "en") for w in words[x]) >= COMMON))
            ]
            if ok:
                return str(line[min(ok, key=lambda x: parents[x])])
            seen |= set(level)
            level = [u for x in level for u in up.get(x, []) if u not in seen]
        return ""

    for r in rows:
        if r[1] not in ("", "Person"):
            r[4] = parent(r[0])
    # Of different things with one name ("crane"), the one that's meant most often keeps it plain and the
    # others say which they are. That's one named above, or in the everyday 1,000, or WordNet's first sense.
    order = {}
    for line in open(pathlib.Path(args.wordnet) / "index.noun", encoding="latin-1"):
        f = line.split()
        if not line.startswith("  "):
            order[f[0].replace("_", " ")] = ["n" + x for x in f[-int(f[2]):]]
    by = collections.defaultdict(list)
    for r in rows:
        if r[1] not in ("", "Person"):
            by[r[1].lower()].append(r)
    for name, same in by.items():
        senses = order.get(name, [])
        same.sort(key=lambda r: (r[0] not in NAMES, r[0] not in everyday, senses.index(r[0]) if r[0] in senses else 99))
        for r in same[1:]:
            kind = next((words[u][0] for u in up.get(r[0], []) if words[u][0].lower() != name), "")
            # Two everyday names for one thing (two sorts of "sunglasses") are better counted together.
            # A banana is a banana, whether it's the fruit or the plant.
            natural = bool(ancestors(r[0]) & NATURAL) and bool(ancestors(same[0][0]) & NATURAL)
            if kind and kind.lower() not in name.split() and not natural and not (r[0] in NAMES and same[0][0] in NAMES):
                r[1] = f"{r[1]} ({kind})"
    return rows


def nature(args):
    groups = {"Plantae": "P", "Fungi": "F", "Chromista": "P"}
    rows = []
    for c in sorted(json.load(open(args.inat))["categories"], key=lambda c: c["id"]):
        if c["kingdom"] == "Animalia":
            g = "B" if c["class"] == "Aves" else "I" if c["phylum"] == "Arthropoda" else "A"
        else:
            g = groups[c["kingdom"]]
        name = c["common_name"][0].upper() + c["common_name"][1:]
        rows.append([c["image_dir_name"], name, "" if c["name"].lower() == name.lower() else c["name"], g])
    return rows


def write(name, rows):
    for r in rows:
        assert not any("\t" in x or "\n" in x for x in r), r
    (ROOT / "models" / f"{name}.tsv").write_text("".join("\t".join(r[1:]) + "\n" for r in rows), encoding="utf-8")
    print(name, len(rows), dict(collections.Counter(r[3] for r in rows)))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--wordnet", required=True)
    ap.add_argument("--timm-info", required=True)
    ap.add_argument("--inat", required=True)
    args = ap.parse_args()
    write("general", general(args))
    write("nature", nature(args))
