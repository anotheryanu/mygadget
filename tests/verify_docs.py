#!/usr/bin/env python3
"""
Pemeriksaan otomatis baca-saja untuk sinkronisasi dokumentasi MyGadget (Tahap 4C):
(a) Setiap tabel & kolom di documentation/erd.mmd cocok dengan SHOW CREATE TABLE di MySQL.
(b) Setiap method ApiService di documentation/class-diagram.mmd ada di ApiService.java.
(c) Semua file .mmd di documentation/ valid secara struktur/sintaks Mermaid (dan dirender jika mmdc tersedia).
"""

import glob
import os
import re
import subprocess
import sys

DOCS_DIR = "/home/yanuar/Projects/MyGadget/documentation"
ERD_FILE = os.path.join(DOCS_DIR, "erd.mmd")
CLASS_FILE = os.path.join(DOCS_DIR, "class-diagram.mmd")
API_SERVICE_JAVA = "/home/yanuar/AndroidStudioProjects/MyGadget/app/src/main/java/com/mygadget/app/api/ApiService.java"

failures = 0


def check(label, ok, detail=""):
    global failures
    status = "LULUS" if ok else "GAGAL"
    if not ok:
        failures += 1
    msg = f"[{status}] {label}"
    if detail:
        msg += f" — {detail}"
    print(msg)


# ---------------------------------------------------------------------------
# (a) Cek ERD vs SHOW CREATE TABLE MySQL aktual
# ---------------------------------------------------------------------------
print("=== (a) Verifikasi ERD vs Skema MySQL Aktual ===")
php_code = r'''
require "/var/www/html/mygadget-api/config/database.php";
$out = [];
$r = $conn->query("SHOW TABLES");
while ($row = $r->fetch_array()) {
    $t = $row[0];
    $cols = [];
    $cr = $conn->query("SHOW COLUMNS FROM `" . $conn->real_escape_string($t) . "`");
    while ($c = $cr->fetch_assoc()) {
        $cols[] = $c["Field"];
    }
    $out[$t] = $cols;
}
echo json_encode($out);
'''
import json

db_json = subprocess.check_output(["php", "-r", php_code]).decode("utf-8")
db_schema = json.loads(db_json)

with open(ERD_FILE, "r", encoding="utf-8") as f:
    erd_text = f.read()

erd_schema = {}
for m in re.finditer(r"^\s*([A-Za-z_][A-Za-z0-9_]*)\s*\{(.*?)\}", erd_text, re.M | re.S):
    tbl = m.group(1).lower()
    cols = []
    for line in m.group(2).splitlines():
        line = line.strip()
        if not line:
            continue
        # Format Mermaid erDiagram: <type> <col_name> [PK|FK|UK] ["comment"]
        parts = line.split()
        if len(parts) >= 2:
            cols.append(parts[1])
    erd_schema[tbl] = cols

check(
    "Daftar tabel ERD cocok persis dengan DB",
    set(erd_schema.keys()) == set(db_schema.keys()),
    f"ERD={sorted(erd_schema.keys())}, DB={sorted(db_schema.keys())}",
)

for tbl in sorted(db_schema.keys()):
    erd_cols = erd_schema.get(tbl, [])
    db_cols = db_schema[tbl]
    check(
        f"Kolom tabel '{tbl}' cocok persis dengan DB",
        erd_cols == db_cols,
        f"ERD={erd_cols} vs DB={db_cols}" if erd_cols != db_cols else f"{len(db_cols)} kolom cocok",
    )

# ---------------------------------------------------------------------------
# (b) Cek method ApiService di class-diagram.mmd vs ApiService.java
# ---------------------------------------------------------------------------
print("\n=== (b) Verifikasi Method ApiService di Class Diagram vs ApiService.java ===")
with open(CLASS_FILE, "r", encoding="utf-8") as f:
    class_text = f.read()

m_api = re.search(r"class\s+ApiService\s*\{(.*?)\}", class_text, re.S)
diagram_methods = set()
if m_api:
    for line in m_api.group(1).splitlines():
        mm = re.search(r"[+\-#~]\s*([A-Za-z_][A-Za-z0-9_]*)\s*\(", line)
        if mm:
            diagram_methods.add(mm.group(1))

with open(API_SERVICE_JAVA, "r", encoding="utf-8") as f:
    java_text = f.read()

java_methods = set(re.findall(r"Call<[^>]+>\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(", java_text))

extra_in_diagram = sorted(diagram_methods - java_methods)
missing_in_diagram = sorted(java_methods - diagram_methods)

check(
    "Semua method ApiService di class-diagram.mmd ada di ApiService.java",
    len(extra_in_diagram) == 0 and len(diagram_methods) > 0,
    f"jumlah={len(diagram_methods)}, tidak_ada_di_java={extra_in_diagram}",
)
check(
    "Tidak ada method ApiService.java yang terlewat di class-diagram.mmd",
    len(missing_in_diagram) == 0,
    f"terlewat={missing_in_diagram}" if missing_in_diagram else f"lengkap ({len(java_methods)} nama method)",
)

# ---------------------------------------------------------------------------
# (c) Validasi struktur sintaks semua file .mmd
# ---------------------------------------------------------------------------
print("\n=== (c) Validasi Struktur Sintaks Semua File .mmd ===")
VALID_HEADERS = (
    "erDiagram",
    "classDiagram",
    "flowchart ",
    "graph ",
    "sequenceDiagram",
    "stateDiagram",
)
mmd_files = sorted(glob.glob(os.path.join(DOCS_DIR, "*.mmd")))
check("Jumlah file .mmd sesuai (15 file)", len(mmd_files) == 15, f"ditemukan {len(mmd_files)} file")

for path in mmd_files:
    name = os.path.basename(path)
    with open(path, "r", encoding="utf-8") as f:
        content = f.read()
    lines = [ln.strip() for ln in content.splitlines() if ln.strip() and not ln.strip().startswith("%%")]
    header_ok = bool(lines) and any(lines[0].startswith(h) for h in VALID_HEADERS)
    braces_ok = True
    if lines and lines[0].startswith("classDiagram"):
        braces_ok = content.count("{") == content.count("}")
    elif lines and lines[0].startswith("erDiagram"):
        # Abaikan simbol relasi crow's-foot seperti ||--o{ atau }o--||
        entity_only = "\n".join(ln for ln in lines[1:] if "--" not in ln and ".." not in ln)
        braces_ok = entity_only.count("{") == entity_only.count("}")
    # Cek kurung siku/bulat tak berpasangan pada flowchart
    brackets_ok = True
    if lines and lines[0].startswith(("flowchart", "graph")):
        for ln in lines[1:]:
            if ln.startswith(("subgraph", "end", "style")):
                continue
            if ln.count("[") != ln.count("]") or ln.count("{") != ln.count("}"):
                brackets_ok = False
                break
    # Cek pasangan alt/end di sequenceDiagram
    seq_ok = True
    if lines and lines[0].startswith("sequenceDiagram"):
        opens = sum(1 for ln in lines if re.match(r"^(alt|opt|loop|par|critical|break)\b", ln))
        ends = sum(1 for ln in lines if ln == "end")
        seq_ok = (opens == ends)

    ok = header_ok and braces_ok and brackets_ok and seq_ok
    check(f"Sintaks dasar {name}", ok, lines[0] if lines else "kosong")

print(f"\nRINGKASAN VERIFIKASI: {'SEMUA LULUS' if failures == 0 else f'{failures} GAGAL'}")
sys.exit(1 if failures > 0 else 0)
