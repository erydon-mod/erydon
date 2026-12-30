#!/usr/bin/env python3
"""Circular Pilaster metadata. Default: preflight. No registration, geometry or pack writes."""
import argparse
import csv
import json
import os
import re
import stat
import sys
import tempfile
from functools import lru_cache
from pathlib import Path

sys.dont_write_bytecode = True
from sync_extra_languages import FORMS, audit, block_name

ROOT = Path(__file__).resolve().parents[1]
os.chdir(ROOT)
R = Path("src/main/resources")
A = R / "assets/erydon"
D = R / "data"
CTM = R / "assets/minecraft/synapheia/erydon"
J = Path("src/main/java/com/oliver/erydon")
T = Path("src/test/java/com/oliver/erydon")
TOOLS = Path("tools")
ROUND = "_column_circular"
FORM = "column_circular_pilaster"
SUFFIX = "_" + FORM
RULE = "a_column_circular_pilaster.properties"
BK = "block.erydon."
LOCALES = ("en_us", "de_de", "es_es", "fr_fr", "ja_jp")
original, pending = {}, {}


def need(ok, msg):
    if not ok:
        raise ValueError(str(msg))


def disk(p):
    return p.read_bytes() if p.exists() else None


def old(p):
    if p not in original:
        original[p] = disk(p)
    return original[p]


def text(p):
    b = pending[p] if p in pending else old(p)
    need(b is not None, f"Missing {p}")
    return b.decode("utf-8")


def put(p, s):
    need(not p.is_absolute() and p.resolve() == ROOT / p, f"Unsafe output: {p}")
    b = s.encode("utf-8")
    if b != old(p):
        pending[p] = b


def nl(s):
    return "\r\n" if "\r\n" in s else "\n"


def owned(p, s):
    if old(p) is None:
        put(p, s)
    else:
        need(text(p).replace("\r\n", "\n") == s, f"Conflicting existing file: {p}")


def anchor_replace(payload, old, new, path):
    import re
    spec = br"\r?\n".join(re.escape(line) for line in old.encode("utf-8").split(b"\n"))
    matches = list(re.finditer(spec, payload))
    if len(matches) != 1:
        raise ValueError(f"{path}: expected one preimage: {old[:160]!r}, found {len(matches)}")
    span = matches[0]
    vicinity = span.group() if b"\n" in span.group() else payload[span.end():].partition(b"\n")[0] + b"\n"
    newline = b"\r\n" if b"\r\n" in vicinity else b"\n"
    after = new.encode("utf-8").replace(b"\n", newline)
    return payload[:span.start()] + after + payload[span.end():]


def edit(p, before, after, marker):
    s = text(p)
    if s.replace("\r\n", "\n").count(after) == 1:
        return
    need(marker not in s, f"Review anchor/conflict: {p}: {marker}")
    put(p, anchor_replace(s.encode("utf-8"), before, after, p).decode("utf-8"))


def pairs(items):
    d = dict(items)
    need(len(d) == len(items), "Duplicate JSON key")
    return d


def obj(p):
    return json.loads(text(p).removeprefix("\ufeff"), object_pairs_hook=pairs)


def dump(v):
    return json.dumps(v, ensure_ascii=False, indent=2) + "\n"


def quote(v):
    return json.dumps(v, ensure_ascii=False)


def append_rows(raw, close, rows, has_entries, indent):
    # Insert before closing whitespace. Preserve all existing entries verbatim.
    head = raw[:close].rstrip()
    eol = nl(raw)
    return (head + ("," if has_entries else "") + eol
            + ("," + eol).join(indent + r for r in rows) + raw[len(head):])


def language(p, entries):
    raw, d = text(p), obj(p)
    missing = {}
    for k, v in entries.items():
        if k in d:
            need(d[k] == v, f"Translation conflict: {p}: {k}")
        else:
            missing[k] = v
    if missing:
        indent = re.search(r'\n([ \t]*)"', raw).group(1)
        out = append_rows(raw, raw.rindex("}"),
                          [quote(k) + ": " + quote(v) for k, v in missing.items()], bool(d), indent)
        need(json.loads(out.removeprefix("\ufeff"), object_pairs_hook=pairs) == d | missing, p)
        put(p, out)


def props(p):
    # Material files use key=value, including continued matchBlocks lists.
    raw = re.sub(r"\\\n[ \t]*", "", p.read_text(encoding="utf-8-sig"))
    return dict(line.strip().split("=", 1) for line in raw.splitlines()
                if "=" in line and not line.lstrip().startswith(("#", "!")))


def signature(d, p):
    tiles = d["tiles"].split()
    w, h = int(d["width"]), int(d["height"])
    need(d["method"] == "repeat" and d.get("faces", "all") == "all"
         and w > 0 and h > 0 and len(tiles) == w*h, f"Unexpected repeat grid: {p}")
    return w, h, tiles


def model_file(model):
    ns, name = model.split(":")
    need(re.fullmatch(r"[a-z0-9_]+", ns) and re.fullmatch(r"[a-z0-9_/.-]+", name)
         and ".." not in name and not name.startswith("/"), model)
    return R / f"assets/{ns}/models/{name}.json"


def model_ids(node):
    if isinstance(node, list):
        for n in node:
            yield from model_ids(n)
    elif isinstance(node, dict):
        if "model" in node:
            yield node["model"]
        for n in node.values():
            yield from model_ids(n)


@lru_cache(None)
def bindings(model):
    d = obj(model_file(model))
    parent = d.get("parent", "")
    inherited = bindings(parent) if parent.startswith("erydon:") else {}
    return inherited | d.get("textures", {})


def tag(kind, name):
    return D / f"erydon/tags/{kind}/{name}.json"


def mirror_tags(refs, targets):
    # Mirror exact direct membership, not substrings. Referencing tags inherit
    # the additions; already-flattened item/namespace bridges get them directly.
    for kind in ("blocks", "items"):
        for p in sorted(D.glob(f"*/tags/{kind}/**/*.json")):
            raw, d = text(p), obj(p)
            vals = d["values"]
            key = lambda e: e if isinstance(e, str) else e["id"]
            seen = {key(e) for e in vals}
            add = {}
            for e in vals:
                dest = refs.get(key(e))
                if dest and dest not in seen:
                    add[dest] = dest if isinstance(e, str) else dict(e, id=dest)
            if not add:
                continue
            if p == tag("blocks", "internal/impermeable"):
                # This one is a sorted generated inventory, not an append-only tag.
                need(vals == sorted(vals), p)
                put(p, dump(dict(d, values=sorted(vals + list(add)))).replace("\n", nl(raw)))
            else:
                m = re.search(r'"values"\s*:\s*(\[)', raw)
                need(m is not None, p)
                end = json.JSONDecoder().raw_decode(raw, m.start(1))[1] - 1
                ind = re.match(r"\s*\n([ \t]*)\S", raw[m.end():])
                rows = [quote(add[k]) for k in sorted(add)]
                out = append_rows(raw, end, rows, bool(vals), ind[1] if ind else "    ")
                need(json.loads(out.removeprefix("\ufeff"))["values"] ==
                     vals + [add[k] for k in sorted(add)], p)
                put(p, out)
        owned(tag(kind, FORM), dump({"replace": False, "values": sorted(targets)}))
        owned(tag(kind, "pilaster"), dump({"replace": False, "values": ["#erydon:" + FORM]}))

    @lru_cache(None)
    def members(kind, name):
        ns, leaf = name.split(":")
        result = set()
        for e in obj(D / f"{ns}/tags/{kind}/{leaf}.json")["values"]:
            s = e if isinstance(e, str) else e["id"]
            if s.startswith("#"):
                result.update(members(kind, s[1:]))
            elif s in targets:
                result.add(s)
        return result

    aged = {x for x in targets if "_aged_" in x}
    for kind in ("blocks", "items"):
        checks = {k: targets for k in (FORM, "pilaster", "column", "column_circular",
                                         "circular", "erydon_blocks")}
        checks.update(block=set(), aged=aged, polished=targets-aged,
                      honed=targets-aged, mirror=targets-aged)
        for stone in {x.split(":")[1].split("_")[0] for x in targets}:
            checks[stone] = {x for x in targets if x.startswith("erydon:" + stone + "_")}
        for k, ids in checks.items():
            need(members(kind, "erydon:" + k) == ids, f"{kind} #{k}")
        need(members(kind, "material:stone") == targets, f"{kind} #material:stone")
    need(members("blocks", "erydon:internal/impermeable") == targets, "impermeable")


# Keep actual registry checks in the existing opt-in, full-registry launch,
# not a guessed regex over the registration implementation of the other job.
REGISTRY_CHECK = '''    private static void checkCircularPilasters() throws java.io.IOException {
        String suffix = "_column_circular_pilaster";
        var expected = new java.util.TreeSet<String>();
        for (var id : Registries.BLOCK.getIds()) {
            if (id.getNamespace().equals("erydon") && id.getPath().endsWith("_column_circular")) {
                expected.add(id.getPath() + "_pilaster");
            }
        }
        require(expected.size() == 54, "Circular column source registry changed");
        for (var ids : List.of(Registries.BLOCK.getIds(), Registries.ITEM.getIds())) {
            var found = new java.util.TreeSet<String>();
            for (var id : ids) if (id.getNamespace().equals("erydon") && id.getPath().contains(suffix)) {
                found.add(id.getPath());
            }
            require(found.equals(expected), "Pilaster registry mismatch: " + found);
        }
        for (var path : expected) {
            var id = new net.minecraft.util.Identifier("erydon", path);
            var item = Registries.ITEM.get(id);
            var block = Registries.BLOCK.get(id);
            require(item instanceof net.minecraft.item.BlockItem bi && bi.getBlock() == block
                    && block.asItem() == item, "Wrong drop/item: " + id);
            var key = ErydonItemOrdering.sortKey(item);
            require(key.shapeName().equals("column_circular_pilaster") && key.shapeOrder() == 91
                    && key.ageOrder() == (path.contains("_aged_") ? 1 : 0), "Wrong sort key: " + id);
            require(ErydonBlockCategories.isArchitecture(path) && ErydonBlockCategories.isColumn(path)
                    && !ErydonBlockCategories.isFullBlock(path)
                    && ErydonBlockCategories.searchTerms(path).containsAll(
                        List.of("half-round column", "attached column", "engaged column")), "Catalogue: " + id);
        }
        for (String lang : List.of("en_us", "de_de", "es_es", "fr_fr", "ja_jp")) {
            try (var in = ItemOrderingLaunchChecks.class.getResourceAsStream("/assets/erydon/lang/" + lang + ".json")) {
                require(in != null, lang);
                var reader = new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8);
                var found = new java.util.TreeSet<String>();
                for (String k : com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().keySet()) {
                    if (k.startsWith("block.erydon.") && k.contains(suffix)) found.add(k.substring("block.erydon.".length()));
                }
                require(found.equals(expected), "Registered pilasters vs " + lang);
            }
        }
    }

'''

CTM_TEST = '''package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.resource.*;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class CircularPilasterCtmTest {
    private static final Path CORE = Path.of("src/main/resources");
    @TempDir Path temp;

    @Test void placedStoneGetsTheMaterialSequenceInEachResourceStack() throws Exception {
        check(null);
        String a = System.getenv("ERYDON_CTM32"), b = System.getenv("ERYDON_CTM64");
        assertEquals(a == null, b == null, "Supply both Collection rule roots or neither");
        if (a == null) return;
        for (String env : List.of("ERYDON_CTM32", "ERYDON_CTM64")) {
            Path rules = Path.of(System.getenv(env)), pack = temp.resolve(env);
            assertTrue(Files.isRegularFile(rules.resolve("aganite/a_aganite_base.properties")), env);
            Path root = pack.resolve("assets/minecraft/synapheia/erydon");
            try (var paths = Files.walk(rules)) {
                for (Path p : paths.filter(f -> f.toString().endsWith(".properties")).toList()) {
                    Path dst = root.resolve(rules.relativize(p));
                    Files.createDirectories(dst.getParent());
                    Files.copy(p, dst);
                }
            }
            Files.writeString(pack.resolve("pack.mcmeta"),
                    "{\\"pack\\":{\\"pack_format\\":15,\\"description\\":\\"Collection rule fixture\\"}}");
            check(pack);
        }
    }

    private void check(Path overlay) throws Exception {
        List<ResourcePack> stack = new ArrayList<>();
        stack.add(new DirectoryResourcePack("native", CORE, true));
        if (overlay != null) stack.add(new DirectoryResourcePack("collection", overlay, false));
        try (var rm = new LifecycledResourceManagerImpl(ResourceType.CLIENT_RESOURCES, stack)) {
            var snapshot = SynapheiaService.publish(SynapheiaManifest.load(rm));
            var ids = JsonParser.parseString(Files.readString(CORE.resolve(
                    "data/erydon/tags/blocks/column_circular_pilaster.json"))).getAsJsonObject().getAsJsonArray("values");
            assertEquals(54, ids.size());
            for (var value : ids) {
                var id = new Identifier(value.getAsString());
                String path = id.getPath(), finish = path.substring(0, path.length() - "_column_circular_pilaster".length());
                String source = finish + "_column_circular";
                var state = JsonParser.parseString(Files.readString(CORE.resolve("assets/erydon/blockstates/" + source + ".json")));
                var model = new Identifier(state.getAsJsonObject().getAsJsonArray("multipart").get(0)
                        .getAsJsonObject().getAsJsonObject("apply").get("model").getAsString());
                Identifier stone;
                try (var r = rm.getResourceOrThrow(model.withPath("models/" + model.getPath() + ".json")).getReader()) {
                    stone = new Identifier(JsonParser.parseReader(r).getAsJsonObject()
                            .getAsJsonObject("textures").get("particle").getAsString());
                }
                var baseId = new Identifier("minecraft", "synapheia/erydon/" + finish + "/a_" + finish + "_base.properties");
                var props = new Properties();
                try (var r = rm.getResourceOrThrow(baseId).getReader()) { props.load(r); }
                var reference = SynapheiaManifest.parseRule(baseId, "material", props, Set.of(id));
                var plan = snapshot.planFor(id);
                assertNotNull(plan, path);
                assertFalse(ErydonModelFamilyIndex.isColumnBlock(path), "Full column wrapper claimed " + path);
                assertTrue(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(id, "")), path);
                assertFalse(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(id, "inventory")), path);
                for (var face : Direction.values()) {
                    var rule = plan.repeatRule(face, stone);
                    assertNotNull(rule, path);
                    assertEquals(Set.of(stone), rule.matchTiles(), path);
                    assertEquals(reference.tiles(), rule.tiles(), path);
                    assertNull(plan.repeatRule(face, new Identifier("minecraft", "block/dirt")), path);
                }
                for (var tile : reference.tiles()) {
                    assertTrue(rm.getResource(tile.withPath("textures/" + tile.getPath() + ".png")).isPresent(), tile::toString);
                }
            }
        }
    }
}
'''

DOC = """Circular Pilasters use one native repeat rule per round-column finish. The
rule matches only the placed stone sprite; replacing the older material rule
does not replace the pilaster rule. The optional fixtures are rule trees, not
images: the stack test proves rule selection and ordered sprite IDs, not the
appearance of 32x/64x pixels.

From the repo root, export `ERYDON_CTM32` and `ERYDON_CTM64` as absolute paths
to the respective `assets/minecraft/synapheia/erydon` trees. After registration and
models land, run:

```sh
python -B tools/pilaster_metadata.py --check --integrated --packs
./gradlew verifyCatalogueTags verifyTranslations auditErydonIdMigration verifyCtmIsolation
./gradlew test --rerun-tasks --tests com.oliver.erydon.client.model.CircularPilasterCtmTest --tests com.oliver.erydon.migration.FullBlockSearchTest --tests com.oliver.erydon.client.PolishedStoneMaterialsTest
./gradlew verifyReiCatalogue -Perydon.catalogueHeap=24G
```

`CircularPilasterCtmTest` mounts each supplied rule tree above native separately.
`verifyReiCatalogue` checks the exact pilaster block/item/locale sets after real
registration. In a client, check a fresh and an aged wall run in each pack for
repeat alignment; inventory icons should retain the authored item model.

"""


def wiring():
    p = J / "item/ErydonBlockCategories.java"
    anchor = '        if (isColumn(path)) {\n            addAll(terms, "pillar"'
    edit(p, anchor, '''        if (path.endsWith("_column_circular_pilaster")) {
            addAll(terms, "pilaster", "circular pilaster", "half-round column", "attached column", "engaged column");
            terms.add(Text.translatable("search.erydon.column_circular_pilaster").getString());
        }
''' + anchor, SUFFIX)
    p = J / "item/ErydonItemOrdering.java"
    a = '            Map.entry("column_circular", 91),'
    # compareTo uses shapeName after shapeOrder: round < pilaster < double.
    edit(p, a, a + '\n            Map.entry("column_circular_pilaster", 91),', FORM)
    a = '''        boolean aged = ErydonIdNaming.isAged(remainder);
        String base = ErydonIdNaming.withoutAged(remainder);'''
    edit(p, a, '''        boolean leadingAge = remainder.startsWith("aged_"); // material prefix was already removed
        boolean aged = leadingAge || ErydonIdNaming.isAged(remainder);
        String base = leadingAge ? remainder.substring("aged_".length()) : ErydonIdNaming.withoutAged(remainder);''',
         "boolean leadingAge")
    p = J / "client/tooltip/ErydonTooltipRegistry.java"
    a = '            family("column_circular", "_column_circular_double"),'
    edit(p, a, '            family("column_circular_pilaster", "_column_circular_pilaster"),\n' + a, FORM)
    p = J / "client/PolishedStoneMaterials.java"
    a = '                || path.endsWith("_column_gothic")'
    edit(p, a, '                || path.endsWith("_column_circular_pilaster")\n' + a, SUFFIX)
    # The pilaster geometry generator registers the dedicated model wrapper.
    a = '"column_square", "column_gothic",'
    edit(TOOLS / "sync_catalogue_tags.py", a, a + ' "column_circular_pilaster",', FORM)
    a = '    "Circular Column":'
    edit(TOOLS / "sync_extra_languages.py", a,
         '    "Circular Pilaster": ("Pilastre semi-circulaire", "半円形の付け柱", "m"),\n' + a, '"Circular Pilaster"')
    p = T / "item/ItemOrderingLaunchChecks.java"
    a = "            com.oliver.erydon.ModBlocks.registerModBlocks();"
    edit(p, a, a + "\n            checkCircularPilasters();", "            checkCircularPilasters();")
    a = "    public static void run() {"
    edit(p, a, REGISTRY_CHECK + a, "void checkCircularPilasters()")
    owned(T / "client/model/CircularPilasterCtmTest.java", CTM_TEST)
    a = "Additional model geometry tooling remains available through:"
    edit(Path("docs/VALIDATION.md"), a, DOC + a, "CircularPilasterCtmTest")


def generate(args):
    wiring()
    mats = set(re.findall(r'material\("([a-z]+)"', text(J / "item/ErydonMaterialSources.java")))
    sources = {p.stem for p in (A / "blockstates").glob("*_column_circular.json")}
    need(len(mats) == 27 and sources == {m + age + ROUND for m in mats for age in ("", "_aged")},
         "Expected exact 27 × fresh/aged round-column sources")
    targets = {s + "_pilaster" for s in sources}
    refs = {"erydon:" + s: "erydon:" + s + "_pilaster" for s in sources}
    refs.update({"erydon:" + m + ROUND + "_aged": "erydon:" + m + "_aged" + SUFFIX for m in mats})
    manifest = D / "erydon/id_migration.tsv"
    if manifest.exists() or args.integrated:
        with manifest.open(encoding="utf-8-sig", newline="") as f:
            for row in csv.DictReader(f, delimiter="\t"):
                a, b = row["old_path"], row["canonical_path"]
                need(SUFFIX not in a and SUFFIX not in b, f"Unexpected pilaster migration: {a} -> {b}")
                if "erydon:" + b in refs:
                    refs["erydon:" + a] = refs["erydon:" + b]

    packs = []
    env = [os.environ.get("ERYDON_CTM" + n) for n in ("32", "64")]
    if args.packs or any(env):
        need(all(env), "Set ERYDON_CTM32 and ERYDON_CTM64 to the two read-only CTM rule roots")
        packs = [Path(x).resolve() for x in env]
        need(len(set(packs + [CTM.resolve()])) == 3, "Need distinct native, 32x and 64x roots")
    need({p.stem for p in (A / "lang").glob("*.json")} == set(LOCALES), "Locale set changed")
    langs = {l: obj(A / f"lang/{l}.json") for l in LOCALES}
    form = ("Pilastre semi-circulaire", "半円形の付け柱", "m")
    need(FORMS.get("Circular Pilaster", form) == form, "Conflicting FR/JA grammar")
    FORMS["Circular Pilaster"] = form
    entries = {l: {} for l in LOCALES}
    words = {
        "en_us": ("Circular Column", "Circular Pilaster"),
        "de_de": ("Rund Säule", "Halbrundpilaster"),
        "es_es": ("Circular Columna", "Pilastra Semicircular"),
    }
    prose = {
        "en_us": ("A half-round column with a flat back for a wall.", "half-round column attached column engaged column"),
        "de_de": ("Eine Halbsäule mit flacher Rückseite für die Wand.", "Halbsäule Wandsäule angelehnte Säule"),
        "es_es": ("Media columna con la parte posterior plana para adosarla a un muro.", "media columna columna adosada columna embebida"),
        "fr_fr": ("Une demi-colonne à dos plat à placer contre un mur.", "demi-colonne colonne adossée colonne engagée"),
        "ja_jp": ("壁に沿わせるために背面を平らにした半円柱です。", "半円柱 付け柱 壁付き柱"),
    }
    for l in LOCALES:
        entries[l]["tooltip.erydon.family." + FORM + ".1"], entries[l]["search.erydon." + FORM] = prose[l]

    loot = D / "erydon/loot_tables/blocks"
    for folder in (loot, A / "blockstates", A / "models/item"):
        found = {p.stem for p in folder.glob("*" + SUFFIX + "*.json")}
        need(found <= targets, f"Noncanonical IDs in {folder}: {found-targets}")
        if args.integrated and folder != loot:
            need(found == targets, f"Peer resources missing in {folder}: {sorted(targets-found)}")

    for s in sorted(sources):
        target, finish = s + "_pilaster", s.removesuffix(ROUND)
        key = BK + target
        for l, (before, after) in words.items():
            label = langs[l][BK + s]
            need(label.endswith(before), f"Source grammar: {l}: {label}")
            entries[l][key] = label.removesuffix(before) + after
        for l in ("fr_fr", "ja_jp"):
            entries[l][key] = block_name(entries["en_us"][key], l)

        state = obj(A / f"blockstates/{s}.json")
        model, = set(model_ids(state))
        sprite = bindings(model)["particle"]
        need(re.fullmatch(r"erydon:block/[a-z0-9_]+", sprite), f"{model}: {sprite}")
        if args.integrated:
            models = set(model_ids(obj(A / f"blockstates/{target}.json")))
            need(models and any(sprite in bindings(m).values() for m in models),
                 f"{target}: placed models do not bind round-column stone {sprite}")

        rel = Path(finish) / f"a_{finish}_base.properties"
        base = props(CTM / rel)
        sig = signature(base, rel)
        for pack in packs:
            need(signature(props(pack / rel), pack / rel) == sig, f"{pack / rel}: tile sequence/grid differs")
            need(not (pack / finish / RULE).exists(), f"{pack}: shadows dedicated {finish}/{RULE}")
        # Do not copy matchBlocks from the base rule (including its legacy aged spellings).
        rule = {"method": "repeat", "width": str(sig[0]), "height": str(sig[1]), "tiles": " ".join(sig[2]),
                "matchBlocks": "erydon:" + target, "matchTiles": sprite, "faces": "all"}
        rule.update({k: base[k] for k in ("connect", "innerSeams", "priority") if k in base})
        owned(CTM / finish / RULE, "".join(f"{k}={v}\n" for k, v in rule.items()))
        owned(loot / (target + ".json"), dump({"type": "minecraft:block", "pools": [{
            "rolls": 1, "entries": [{"type": "minecraft:item", "name": "erydon:" + target}],
            "conditions": [{"condition": "minecraft:survives_explosion"}]}]}))

    for l, add in entries.items():
        p = A / f"lang/{l}.json"
        language(p, add)
        names = obj(p)
        need({k[len(BK):] for k in names if k.startswith(BK) and SUFFIX in k} == targets, p)
        if args.integrated:
            audit(obj(A / "lang/en_us.json"), names, p)
    mirror_tags(refs, {"erydon:" + t for t in targets})
    products = set(refs) | set(refs.values())
    for p in D.glob("*/recipes/**/*.json"):
        result = obj(p).get("result")
        if isinstance(result, dict):
            result = result.get("item", result.get("id"))
        need(not isinstance(result, str) or result not in products, f"Review vanilla recipe parity: {p}")


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    mode = ap.add_mutually_exclusive_group()
    mode.add_argument("--apply", action="store_true")
    mode.add_argument("--check", action="store_true", help="read only; fail on pending metadata")
    ap.add_argument("--packs", action="store_true", help="require both Collection rule roots")
    ap.add_argument("--integrated", action="store_true", help="also require peer resources and locale parity")
    args = ap.parse_args()
    generate(args)
    print(f"54 canonical pilasters; {len(pending)} metadata files to change")
    if args.apply:
        # Preflight every destination before the first write; replace each file atomically.
        for p in pending:
            need(disk(p) == original[p], f"Changed during preflight: {p}")
        for p, b in sorted(pending.items()):
            p.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.NamedTemporaryFile(dir=p.parent, delete=False) as f:
                tmp = Path(f.name)
                f.write(b)
            try:
                need(disk(p) == original[p], f"Concurrent edit: {p}")
                tmp.chmod(stat.S_IMODE(p.stat().st_mode) if p.exists() else 0o644)
                os.replace(tmp, p)
            finally:
                tmp.unlink(missing_ok=True)
    elif args.check and pending:
        sys.exit("Stale metadata; first pending path: " + str(min(pending)))


if __name__ == "__main__":
    main()
