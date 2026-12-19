"""List the Gemini models the key can use for generateContent. The key is never printed.
It comes from the GEMINI_API_KEY environment variable (a GitHub Actions secret), never the code."""
import json, os, urllib.request

key = os.environ.get("GEMINI_API_KEY", "").strip()
if not key:
    print("PROBE skipped: GEMINI_API_KEY isn't set")
    raise SystemExit(0)
req = urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200",
                             headers={"x-goog-api-key": key})
try:
    with urllib.request.urlopen(req, timeout=40) as r:
        models = json.loads(r.read().decode()).get("models", [])
    for m in models:
        if "generateContent" in m.get("supportedGenerationMethods", []):
            print("MODEL", m["name"].replace("models/", ""))
except Exception as e:
    print("PROBE failed:", type(e).__name__, str(e)[:200].replace(key, "<key>"))
