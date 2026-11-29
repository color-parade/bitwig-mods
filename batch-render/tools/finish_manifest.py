#!/usr/bin/env python3
"""Writes the finished mod.json from the source mod.json and the mod kit's hooks.json.

  python3 tools/finish_manifest.py <source mod.json> <hooks.json> > <out>/mod.json

This is BML's own kit_manifest() from Patchbay's tools/build_mod.py (MIT licence,
https://github.com/shaboogen-dev/Patchbay), copied so the mod can be built from a BML tester
install, which doesn't ship tools/. It follows docs/sdk/building.md, "The finished mod.json".
"""
import json
import re
import sys

MANIFEST_ORDER = ["manifest_version", "package_type", "mod", "built_against", "helper", "targets", "hooks", "fields", "opens"]


def kit_manifest(mod: str, manifest: dict, found: dict) -> str:
    m = json.loads(json.dumps(manifest))
    targets = m.setdefault("targets", {})
    by_physical = {json.dumps(t, sort_keys=True): tid for tid, t in targets.items()}

    def target_id(physical: dict) -> str:
        key = json.dumps(physical, sort_keys=True)
        if key not in by_physical:
            base = physical["class"] if physical["kind"] == "class" else f"{physical['owner']}.{physical['name']}"
            base = base.replace("/", ".").replace("$", "_")
            base = re.sub(r"[^A-Za-z0-9_.-]", "", base)
            tid, n = base, 2
            while tid in targets:
                tid, n = f"{base}-{n}", n + 1
            targets[tid] = physical
            by_physical[key] = tid
        return by_physical[key]

    hooks = m.get("hooks", [])
    for h in found["hooks"]:
        out = {"id": h["id"], "target": target_id(h["target"]), "transform": h["transform"]}
        if "returns" in h:
            out["returns"] = h["returns"]
        if "method_from" in h:
            out["method"] = {"from_target": target_id(h["method_from"])}
            out["body"] = {"template": h["body"]}
        if "match" in h:
            mt = h["match"]
            out["match"] = ({"opcode": mt["opcode"], "target": target_id(mt["target"]), "occurrence": mt["occurrence"]}
                            if "target" in mt else
                            {"opcode": mt["opcode"], "owner": mt["owner"], "name": mt["name"],
                             "descriptor": mt["descriptor"], "occurrence": mt["occurrence"]})
        out["bridge"] = h["bridge"]
        hooks.append(out)
    ids = [h["id"] for h in hooks]
    if len(ids) != len(set(ids)):
        raise SystemExit(f"{mod}: duplicate hook IDs")
    m["hooks"] = hooks
    if found.get("fields"):
        raise SystemExit(f"{mod}: this script doesn't handle @AddField; use BML's tools/build_mod.py")
    classes = found["hook_classes"]
    if len(classes) > 1:
        raise SystemExit(f"{mod}: @Hook methods are spread over {classes}; keep them in one class")
    if classes:
        helper = m.setdefault("helper", {"jar": "helper.jar", "class": classes[0]})
        if helper.get("class") != classes[0]:
            raise SystemExit(f"{mod}: mod.json names helper class {helper.get('class')} but the hooks are in {classes[0]}")
    if found["access"]:
        m["opens"] = sorted({target_id(a) for a in found["access"]})
    ordered = {k: m[k] for k in MANIFEST_ORDER if k in m}
    ordered.update({k: v for k, v in m.items() if k not in ordered})
    return json.dumps(ordered, indent=2, ensure_ascii=False) + "\n"


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    with open(sys.argv[1], encoding="utf-8") as f:
        manifest = json.load(f)
    with open(sys.argv[2], encoding="utf-8") as f:
        found = json.load(f)
    sys.stdout.write(kit_manifest(manifest["mod"]["id"], manifest, found))
