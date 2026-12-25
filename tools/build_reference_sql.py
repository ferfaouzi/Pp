"""Écrit la migration des données de référence (lieux et catalogue) depuis les mêmes sources que l'application."""
import json, pathlib, re
root = pathlib.Path(__file__).resolve().parent.parent
find = lambda name: next(p for p in root.rglob(name) if "build" not in p.parts)
q = lambda s: "'" + str(s).replace("'", "''") + "'"
arr = lambda l: "'{" + ",".join(l) + "}'"
cat = json.loads(find("catalog.json").read_text())
gov = re.findall(r'"(\w+)" to LocalizedText\("([^"]+)", "([^"]+)", "([^"]+)"\)', find("Catalog.kt").read_text())
dele = [l.split("|") for l in re.findall(r"^\s*(\d+\|.+)$", find("Delegations.kt").read_text(), re.M)]
assert len(gov) == 24 and len(dele) == 279, (len(gov), len(dele))
center = {}
for d in dele: center.setdefault(d[1], []).append((float(d[4]), float(d[5])))
out = ["-- Généré par tools/build_reference_sql.py. Lieux : © les contributeurs d'OpenStreetMap, licence ODbL 1.0 ; codes INS.",
       "insert into public.governorates values\n" + ",\n".join("  (%s, %s, %s, %s, %.4f, %.4f)" % (q(i), q(f), q(a), q(e), sum(p[0] for p in center[i]) / len(center[i]), sum(p[1] for p in center[i]) / len(center[i])) for i, f, a, e in gov) + ";",
       "insert into public.delegations values\n" + ",\n".join("  (%s, %s, %s, %s, %s, %s)" % (q(d[0]), q(d[1]), q(d[2]), q(d[3]), d[4], d[5].strip()) for d in dele) + ";",
       "insert into app.catalog_extras (attributes, photo_guides) values (%s, %s);" % (q(json.dumps(cat["attributes"], ensure_ascii=False)), q(json.dumps(cat["photoGuides"], ensure_ascii=False))),
       "insert into public.categories (id, icon, name_fr, name_ar, name_en, attributes, photo_guide, position) values\n" + ",\n".join("  (%s, %s, %s, %s, %s, %s, %s, %d)" % (q(c["id"]), q(c["icon"]), q(c["name"]["fr"]), q(c["name"]["ar"]), q(c["name"]["en"]), arr(c.get("attributes", [])), q(c.get("photoGuide", "default")), n) for n, c in enumerate(cat["categories"])) + ";",
       "insert into public.subcategories (category_id, id, name_fr, name_ar, name_en, attributes, photo_guide, position) values\n" + ",\n".join("  (%s, %s, %s, %s, %s, %s, %s, %d)" % (q(c["id"]), q(s["id"]), q(s["name"]["fr"]), q(s["name"]["ar"]), q(s["name"]["en"]), arr(s.get("attributes", [])), q(s["photoGuide"]) if s.get("photoGuide") else "null", n) for c in cat["categories"] for n, s in enumerate(c["subcategories"])) + ";"]
(root / "supabase/migrations/20261225100400_reference.sql").write_text("\n\n".join(out) + "\n")
print(len(gov), "gouvernorats,", len(dele), "délégations,", len(cat["categories"]), "rubriques")
