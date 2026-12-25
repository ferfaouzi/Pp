#!/usr/bin/env python3
"""Cherche les failles connues (osv.dev) des bibliothèques réellement livrées dans l'APK, et de celles du tableau de bord.
usage : ./gradlew :app:dependencies --configuration releaseRuntimeClasspath | tools/ci/check_dependencies.py admin-web/package-lock.json"""
import json, re, sys, urllib.request

found = {}
for line in sys.stdin:
    m = re.search(r"--- ([\w.-]+):([\w.-]+)(?::([\w.+-]+))?(?: -> ([\w.+-]+))?", line)
    if m and (m[4] or m[3]): found[(f"{m[1]}:{m[2]}", "Maven")] = m[4] or m[3]
if len(found) < 20: sys.exit("Liste des bibliothèques illisible : contrôle impossible.")
for lock in sys.argv[1:]:
    for path, p in json.load(open(lock))["packages"].items():
        if path: found[(path.split("node_modules/")[-1], "npm")] = p["version"]
names = [(n, e, v) for (n, e), v in found.items()]
def post(url, body): return json.load(urllib.request.urlopen(urllib.request.Request(url, json.dumps(body).encode(), {"Content-Type": "application/json"}), timeout=60))
results = post("https://api.osv.dev/v1/querybatch", {"queries": [{"package": {"name": n, "ecosystem": e}, "version": v} for n, e, v in names]})["results"]
bad = [(n, v, [x["id"] for x in r["vulns"]]) for (n, e, v), r in zip(names, results) if r.get("vulns")]
for n, v, ids in bad: print(f"::error::{n} {v} : {', '.join(ids)} (https://osv.dev/{ids[0]})")
print(f"{len(names)} bibliothèques contrôlées, {len(bad)} avec une faille connue"); sys.exit(1 if bad else 0)
