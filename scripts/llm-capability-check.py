"""The capability check of v2 plan 6.1 (Sprint 1, 2026-10-26): six lines against the hosted model, run again whenever the model setting changes.
Sends REAL calls with the key in the repository's .env (APP_LLM_API_KEY), which it never prints. Costs well under one US cent. Never part of CI.
Needs Pillow (for the image line).

Usage (from the repository root):
    python scripts/llm-capability-check.py . accounts/fireworks/models/deepseek-v4p1-flash-1017 none
  arguments: the repository root, the model ID, and optionally reasoning_effort (none switches thinking off).
"""
import base64, io, json, statistics, sys, time, urllib.request, urllib.error, pathlib

root = pathlib.Path(sys.argv[1])
MODEL = sys.argv[2]
EFFORT = sys.argv[3] if len(sys.argv) > 3 else None
KEY = ""
for line in (root / ".env").read_text(encoding="utf-8").splitlines():
    if line.startswith("APP_LLM_API_KEY="):
        KEY = line.split("=", 1)[1].strip().strip('"')
URL = "https://api.fireworks.ai/inference/v1/chat/completions"


def post(body, stream=False, timeout=120):
    if EFFORT and "reasoning_effort" not in body:
        body["reasoning_effort"] = EFFORT
    req = urllib.request.Request(URL, data=json.dumps(body).encode(), method="POST",
                                 headers={"Authorization": "Bearer " + KEY, "Content-Type": "application/json", "x-session-affinity": "capcheck-sprint1"})
    return urllib.request.urlopen(req, timeout=timeout)


def call(body):
    try:
        with post(body) as r:
            return json.loads(r.read())
    except urllib.error.HTTPError as e:
        return {"_error": e.code, "_body": e.read().decode()[:400]}


def stream(body):
    body = dict(body, stream=True, stream_options={"include_usage": True})
    t0 = time.time()
    first = None
    text, reasoning, usage, chunks = [], [], None, 0
    try:
        with post(body) as r:
            for raw in r:
                raw = raw.decode().strip()
                if not raw.startswith("data:"):
                    continue
                data = raw[5:].strip()
                if data == "[DONE]":
                    break
                j = json.loads(data)
                if j.get("usage"):
                    usage = j["usage"]
                for c in j.get("choices", []):
                    d = c.get("delta", {})
                    if d.get("content"):
                        if first is None:
                            first = time.time() - t0
                        text.append(d["content"]); chunks += 1
                    if d.get("reasoning_content"):
                        reasoning.append(d["reasoning_content"])
    except urllib.error.HTTPError as e:
        return {"_error": e.code, "_body": e.read().decode()[:400]}
    return {"ttft": first, "total": time.time() - t0, "text": "".join(text), "reasoning_chars": len("".join(reasoning)),
            "usage": usage, "chunks": chunks}


results = {}

# 1. streaming
s = stream({"model": MODEL, "max_tokens": 200, "messages": [{"role": "user", "content": "In two sentences, what is a CV?"}]})
results["1 streaming"] = {"ok": bool(s.get("text")) and s.get("chunks", 0) > 1, "chunks": s.get("chunks"), "ttft": s.get("ttft"),
                          "reasoning_chars": s.get("reasoning_chars"), "err": s.get("_body")}

# 2. tool round trip with two tools
tools = [
    {"type": "function", "function": {"name": "get_profile", "description": "Read the signed-in student's profile.",
                                      "parameters": {"type": "object", "properties": {}}}},
    {"type": "function", "function": {"name": "get_career", "description": "Read one career's profile by name.",
                                      "parameters": {"type": "object", "properties": {"career": {"type": "string"}},
                                                     "required": ["career"]}}},
]
msgs = [{"role": "system", "content": "You are a career assistant. Use tools to read data; never guess it."},
        {"role": "user", "content": "What does a Data Analyst do, and is it a fit for my profile?"}]
r1 = call({"model": MODEL, "messages": msgs, "tools": tools, "max_tokens": 600})
ok2, detail2 = False, ""
if "_error" in r1:
    detail2 = r1["_body"]
else:
    m = r1["choices"][0]["message"]
    calls = m.get("tool_calls") or []
    names = [c["function"]["name"] for c in calls]
    if calls:
        msgs.append({"role": "assistant", "content": m.get("content"), "tool_calls": calls})
        fake = {"get_profile": {"degree": "BSc Statistics", "skills": ["Excel", "R"]},
                "get_career": {"title": "Data Analyst", "tasks": ["clean data", "build dashboards"]}}
        for c in calls:
            msgs.append({"role": "tool", "tool_call_id": c["id"], "content": json.dumps(fake.get(c["function"]["name"], {}))})
        r2 = call({"model": MODEL, "messages": msgs, "tools": tools, "max_tokens": 600})
        if "_error" in r2:
            detail2 = r2["_body"]
        else:
            final = r2["choices"][0]["message"].get("content") or ""
            ok2 = len(final) > 40
            detail2 = "tools called: %s; final answer %d chars" % (names, len(final))
    else:
        detail2 = "no tool call made"
results["2 tool round trip"] = {"ok": ok2, "detail": detail2}

# 3. response_format JSON schema (the CV review schema, with a career)
skills = ["SQL", "Excel", "Data visualisation"]
evidence = {"type": "object", "required": ["shown", "quote"], "properties": {"shown": {"type": "boolean"}, "quote": {"type": "string"}}}
sugg = {"type": "object", "required": ["section", "quote", "change"],
        "properties": {"section": {"type": "string"}, "quote": {"type": "string"}, "change": {"type": "string"}}}
panel = {"type": "array", "maxItems": 3, "items": sugg}
schema = {"type": "object", "required": ["content", "structure", "presentation", "relevance"],
          "properties": {"content": panel, "structure": panel, "presentation": panel,
                         "relevance": {"type": "object", "required": skills, "properties": {s_: evidence for s_ in skills}}}}
cv = ("Jane Doe\nBSc Statistics, University of Nairobi, 2025\nSkills: Excel, R, SQL\n"
      "Intern, Kenya Revenue Authority, 2024: built weekly Excel reports for the tax-compliance team.\n")
r3 = call({"model": MODEL, "max_tokens": 4000,
           "messages": [{"role": "system", "content": "Review the CV for a Data Analyst role. Give feedback only. Reply in JSON."},
                        {"role": "user", "content": "<cv>\n" + cv + "</cv>"}],
           "response_format": {"type": "json_schema", "json_schema": {"name": "cv_review", "schema": schema, "strict": True}}})
ok3, detail3 = False, ""
if "_error" in r3:
    detail3 = r3["_body"]
else:
    content = r3["choices"][0]["message"].get("content") or ""
    try:
        j = json.loads(content)
        ok3 = set(j["relevance"].keys()) == set(skills) and all(k in j for k in ("content", "structure", "presentation"))
        detail3 = "valid JSON; keys exact: %s; finish=%s" % (ok3, r3["choices"][0].get("finish_reason"))
    except Exception as e:
        detail3 = "not valid JSON: %s | %s" % (e, content[:200])
results["3 json schema"] = {"ok": ok3, "detail": detail3}

# 4. image input
from PIL import Image, ImageDraw, ImageFont
img = Image.new("RGB", (900, 260), "white")
d = ImageDraw.Draw(img)
try:
    font = ImageFont.truetype("arial.ttf", 38)
except Exception:
    font = ImageFont.load_default()
d.text((30, 40), "JANE DOE - Data Analyst", fill="black", font=font)
d.text((30, 110), "Built a Power BI dashboard for KRA", fill="black", font=font)
buf = io.BytesIO(); img.save(buf, "PNG")
b64 = base64.b64encode(buf.getvalue()).decode()
r4 = call({"model": MODEL, "max_tokens": 1500,
           "messages": [{"role": "user", "content": [
               {"type": "text", "text": "Copy the text in this image exactly."},
               {"type": "image_url", "image_url": {"url": "data:image/png;base64," + b64}}]}]})
if "_error" in r4:
    results["4 image input"] = {"ok": False, "detail": r4["_body"]}
else:
    t = (r4["choices"][0]["message"].get("content") or "")
    results["4 image input"] = {"ok": "power bi" in t.lower(), "detail": t[:120]}

# 5 and 6. typical prompt: ~6,000 tokens of stable prefix; five runs; cached tokens
kb = root / "datasets" / "knowledge-base" / "documents"
docs = sorted(kb.glob("*.md"))[:12]
prefix = "Passages from the platform's knowledge base:\n\n"
for p in docs:
    prefix += p.read_text(encoding="utf-8")[:2200] + "\n\n"
    if len(prefix) > 20000:
        break
system = ("You are a career assistant for students in Kenya. Answer from the passages, cite them as [1], [2]. "
          "Be concise and plain.\n\n" + prefix)
questions = ["How do I prepare for a graduate job interview?", "What should a CV for a first job contain?",
             "How do I use the STAR method?", "What is a career in data analysis like?", "How do I start looking for an attachment?"]
runs = []
for q in questions:
    s = stream({"model": MODEL, "max_tokens": 700,
                "messages": [{"role": "system", "content": system}, {"role": "user", "content": q}]})
    runs.append(s)
    time.sleep(0.5)
ttfts = [r["ttft"] for r in runs if r.get("ttft")]
totals = [r["total"] for r in runs if r.get("total")]
usages = [r.get("usage") or {} for r in runs]
cached = [(u.get("prompt_tokens_details") or {}).get("cached_tokens") for u in usages]
results["5 latency (5 runs)"] = {
    "ok": bool(ttfts) and statistics.median(ttfts) < 3,
    "median_ttft": round(statistics.median(ttfts), 2) if ttfts else None, "ttfts": [round(x, 2) for x in ttfts],
    "median_total": round(statistics.median(totals), 2) if totals else None,
    "prompt_tokens": [u.get("prompt_tokens") for u in usages], "completion_tokens": [u.get("completion_tokens") for u in usages],
    "reasoning_chars": [r.get("reasoning_chars") for r in runs]}
results["6 usage reports cached tokens"] = {"ok": any(c is not None for c in cached), "cached_tokens_per_run": cached,
                                            "sample_usage_keys": sorted((usages[-1] or {}).keys())}
print(json.dumps({"model": MODEL, "effort": EFFORT, "results": results}, indent=2))
