"""Report actual archive sizes/ABI inventory. No claims of measured runtime RAM or battery."""
import hashlib, json, pathlib, zipfile
root = pathlib.Path.home() / ".gradle/caches/modules-2/files-2.1"
aar = sorted((root / "com.tencent.wcdb/main/2.1.15").glob("*/*.aar"))
if len(aar) != 1:
    raise SystemExit(f"expected one resolved WCDB AAR, got {len(aar)}")
def inspect(path):
    with zipfile.ZipFile(path) as z:
        native = [{"path": i.filename, "bytes": i.file_size, "compressed_bytes": i.compress_size}
                  for i in z.infolist() if i.filename.endswith(".so")]
        legal = [i.filename for i in z.infolist() if any(s in i.filename.lower()
                 for s in ("license", "notice", "copyright"))]
    return {"name": path.name, "bytes": path.stat().st_size,
            "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
            "native": native, "legal_entry_names": legal}
apk = pathlib.Path("app/build/outputs/apk/debug/app-debug.apk")
report = {"scope": "standalone debug laboratory, not product APK; no baseline delta",
          "wcdb_aar": inspect(aar[0]), "lab_apk": inspect(apk)}
print(json.dumps(report, indent=2))
