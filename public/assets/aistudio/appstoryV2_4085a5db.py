#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Studio Cerita - Pembuat video story telling vertikal 9:16
(Flask + FFmpeg + Pillow + Cloudflare Workers AI untuk gambar)

Alur : Ide -> Rancangan lengkap (AI) -> Narasi (audio dari kamu) -> Gambar (Cloudflare) -> Render MP4
Jalankan di Termux / PC:   python app.py     lalu buka http://127.0.0.1:5000
Butuh : pip install flask requests pillow   dan   ffmpeg
"""
import os, re, io, json, time, uuid, math, base64, random, shutil, subprocess, threading, traceback
from pathlib import Path

import requests
from flask import Flask, request, jsonify, send_file, Response, abort
from PIL import Image, ImageDraw, ImageFont, ImageFilter, ImageEnhance
from concurrent.futures import ThreadPoolExecutor
from werkzeug.exceptions import HTTPException

BASE = Path(__file__).resolve().parent
DATA = BASE / "data"
PROJ = DATA / "projects"
for _d in (PROJ,):
    _d.mkdir(parents=True, exist_ok=True)
SETTINGS_FILE = DATA / "settings.json"
LOCK = threading.RLock()

app = Flask(__name__)
app.config["MAX_CONTENT_LENGTH"] = 1024 * 1024 * 1024

# ----------------------------------------------------------------------------
# Pengaturan
# ----------------------------------------------------------------------------
CF_MODELS = {
    "@cf/black-forest-labs/flux-1-schnell": "FLUX.1 schnell (kualitas bagus, cepat, persegi)",
    "@cf/bytedance/stable-diffusion-xl-lightning": "SDXL Lightning (cepat, bisa 9:16)",
    "@cf/stabilityai/stable-diffusion-xl-base-1.0": "SDXL Base (lebih lambat, bisa 9:16)",
}

DEFAULTS = {
    "provider": "gemini",
    "providers": {
        "gemini": {"label": "Google Gemini", "key": "", "model": "gemini-2.5-flash"},
        "groq": {"label": "Groq", "key": "", "model": "openai/gpt-oss-120b",
                 "base_url": "https://api.groq.com/openai/v1"},
        "openrouter": {"label": "OpenRouter", "key": "", "model": "google/gemma-3-27b-it",
                       "base_url": "https://openrouter.ai/api/v1"},
        "custom": {"label": "Kustom (OpenAI-compatible)", "key": "", "model": "", "base_url": ""},
    },
    "cf": {"account_id": "", "token": "", "model": "@cf/black-forest-labs/flux-1-schnell", "steps": 4},
    "image_provider": "cloudflare",
    "gimg": {"model": "gemini-nano-banana-2.1"},
    "quality": "normal",
    "layout": "auto",
    "brand": "",
    "music_volume": 0.14,
    "intro": True,
    "outro": True,
    "outro_title": "TAMAT",
    "outro_sub": "Ikuti untuk cerita berikutnya",
}
QUALITY = {"ringan": (540, 960, 15), "normal": (720, 1280, 24), "tajam": (1080, 1920, 30)}

# ----------------------------------------------------------------------------
# Gaya teks & transisi - ubah angka di sini bila ingin menyesuaikan
# ----------------------------------------------------------------------------
STYLE = {
    "title_sizes": (54, 50, 46, 42, 38),  # ukuran judul adegan (px pada lebar 720), dicoba dari besar ke kecil
    "title_x": 0.06,          # jarak judul dari tepi kiri (porsi lebar layar)
    "title_y": 0.066,         # jarak judul dari atas (porsi tinggi layar)
    "title_w": 0.62,          # lebar maksimum judul (porsi lebar layar); sisanya untuk stiker di kanan atas
    "title_lines": 2,         # maksimum baris judul
    "title_weight": 700,      # ketebalan font judul (hanya untuk font variabel)
    "body_weight": 700,       # ketebalan font caption (hanya untuk font variabel)
    "cap_hl": "key",          # sorot kata di caption: "word" = tiap kata, "key" = kata penting saja, "none"
    "cap_min_w": 0.56,        # lebar minimum kotak caption (porsi lebar layar) agar kotak tidak berubah-ubah
    "soft_transitions": True, # True = hanya transisi lembut (fade/dissolve/smooth) supaya konsisten
    "trans_max": 0.4,         # durasi maksimum transisi (detik)
}
STOPWORDS = set("di ke dari yang dan atau itu ini untuk dengan pada akan saat juga adalah ada tak tidak kita aku "
                "kamu mu ku nya se lalu tapi namun karena agar bila jika oleh para saya kami mereka dia sudah "
                "telah lagi pun dalam bagi tetapi sebuah seorang".split())
SOFT_TR = {"fade", "fadeblack", "fadewhite", "dissolve", "smoothleft", "smoothright"}
SOFT_MAP = {"slideleft": "smoothleft", "slideright": "smoothright", "wipeleft": "smoothleft",
            "wiperight": "smoothright"}

DEPRECATED_MODELS = {
    "meta-llama/llama-4-scout-17b-16e-instruct": "openai/gpt-oss-120b",
    "meta-llama/llama-4-maverick-17b-128e-instruct": "openai/gpt-oss-120b",
    "llama-3.3-70b-versatile": "openai/gpt-oss-120b",
    "llama-3.1-8b-instant": "openai/gpt-oss-120b",
    "google/gemma-3-27b-it:free": "google/gemma-3-27b-it",
}


def load_settings():
    s = json.loads(json.dumps(DEFAULTS))
    if SETTINGS_FILE.exists():
        try:
            saved = json.loads(SETTINGS_FILE.read_text("utf-8"))
            for k, v in saved.items():
                if k == "providers":
                    for pn, pv in v.items():
                        s["providers"].setdefault(pn, {}).update(pv)
                elif k in ("cf", "gimg") and isinstance(v, dict):
                    s[k].update(v)
                else:
                    s[k] = v
        except Exception:
            pass
    for pv in s["providers"].values():
        if pv.get("model") in DEPRECATED_MODELS:
            pv["model"] = DEPRECATED_MODELS[pv["model"]]
    return s


def save_settings(s):
    SETTINGS_FILE.write_text(json.dumps(s, ensure_ascii=False, indent=2), "utf-8")


# ----------------------------------------------------------------------------
# Penyedia AI teks
# ----------------------------------------------------------------------------
class AIError(Exception):
    pass


def extract_json(text):
    text = (text or "").strip()
    text = re.sub(r"^```(?:json)?|```$", "", text, flags=re.M).strip()
    a, b = text.find("{"), text.rfind("}")
    if a < 0 or b < 0:
        raise AIError("Jawaban AI bukan JSON. Coba ulangi atau ganti model.")
    try:
        return json.loads(text[a:b + 1])
    except json.JSONDecodeError as e:
        raise AIError(f"JSON dari AI rusak ({e}). Coba ulangi.")


def call_ai(settings, system, user_text, temperature=0.85, _retry=False):
    name = settings["provider"]
    cfg = settings["providers"].get(name, {})
    if not cfg.get("key"):
        raise AIError(f"API key {cfg.get('label', name)} belum diisi di menu Pengaturan (⚙).")
    if not cfg.get("model"):
        raise AIError("Nama model belum diisi di Pengaturan.")
    r = None
    for attempt in range(3):
        if name == "gemini":
            body = {
                "system_instruction": {"parts": [{"text": system}]},
                "contents": [{"role": "user", "parts": [{"text": user_text}]}],
                "generationConfig": {"temperature": temperature, "responseMimeType": "application/json",
                                     "maxOutputTokens": 8192},
            }
            url = f"https://generativelanguage.googleapis.com/v1beta/models/{cfg['model']}:generateContent"
            r = requests.post(url, headers={"x-goog-api-key": cfg["key"]}, json=body, timeout=240)
        else:
            base = (cfg.get("base_url") or "").rstrip("/")
            if not base:
                raise AIError("Base URL belum diisi di Pengaturan.")
            body = {"model": cfg["model"], "temperature": temperature, "max_tokens": 7000,
                    "messages": [{"role": "system", "content": system}, {"role": "user", "content": user_text}]}
            if attempt == 0:
                body["response_format"] = {"type": "json_object"}
            r = requests.post(base + "/chat/completions", json=body, timeout=240,
                              headers={"Authorization": f"Bearer {cfg['key']}"})
        if r.status_code in (429, 500, 502, 503) and attempt < 2:
            time.sleep(4 * (attempt + 1))
            continue
        if r.status_code == 400 and name != "gemini" and attempt == 0:
            continue
        break
    if r.status_code != 200:
        msg = r.text[:300]
        try:
            e = r.json().get("error", {})
            msg = e.get("message", msg) if isinstance(e, dict) else str(e)
        except Exception:
            pass
        m = re.search(r"slug instead:\s*([\w\-./:]+)", msg)
        if m and not _retry:  # penyedia menyarankan nama model pengganti
            new = m.group(1).rstrip(".")
            cfg["model"] = new
            try:
                cur = load_settings()
                cur["providers"][name]["model"] = new
                save_settings(cur)
            except Exception:
                pass
            return call_ai(settings, system, user_text, temperature, True)
        low = msg.lower()
        hint = ""
        if r.status_code in (400, 404) and any(w in low for w in (
                "decommission", "deprecat", "not found", "does not exist", "unavailable", "no endpoints")):
            hint = " → Model ini tidak tersedia lagi. Buka ⚙ Pengaturan, tekan 'Cek daftar model', pilih model lain."
        raise AIError(f"{cfg.get('label', name)} error {r.status_code}: {msg}{hint}")
    j = r.json()
    try:
        if name == "gemini":
            return "".join(p.get("text", "") for p in j["candidates"][0]["content"]["parts"])
        return j["choices"][0]["message"]["content"]
    except (KeyError, IndexError, TypeError):
        raise AIError("Respons AI kosong atau diblokir. Coba ulangi / ubah ide.")


# ----------------------------------------------------------------------------
# Generator gambar: Cloudflare Workers AI
# ----------------------------------------------------------------------------
NEG_PROMPT = ("text, letters, words, watermark, logo, signature, caption, photo, photorealistic, 3d render, "
              "blurry, low quality, deformed face, extra fingers, extra limbs, cropped, duplicate")


def cf_generate(S, prompt, seed=None, steps=None):
    """Mengembalikan PIL.Image RGB. Otomatis menyesuaikan nama parameter bila API menolaknya."""
    cf = S["cf"]
    acc, tok, model = cf.get("account_id", "").strip(), cf.get("token", "").strip(), cf.get("model", "").strip()
    if not acc or not tok:
        raise AIError("Cloudflare Account ID / API Token belum diisi di ⚙ Pengaturan.")
    url = f"https://api.cloudflare.com/client/v4/accounts/{acc}/ai/run/{model}"
    body = {"prompt": prompt[:1900]}
    steps = max(1, min(8, int(steps or cf.get("steps") or 4)))
    if "flux" in model:
        body["steps"] = steps
    else:
        body.update({"width": 768, "height": 1344, "negative_prompt": NEG_PROMPT})
        body["num_steps"] = steps if "lightning" in model else 20
        if "lightning" not in model:
            body["guidance"] = 7.5
        if seed is not None:
            body["seed"] = int(seed) % 2147483647
    r, tried, attempt = None, set(), 0
    while attempt < 7:
        attempt += 1
        try:
            r = requests.post(url, json=body, headers={"Authorization": f"Bearer {tok}"}, timeout=180)
        except requests.RequestException as e:
            if attempt >= 5:
                raise AIError(f"Koneksi ke Cloudflare gagal: {e}")
            time.sleep(4)
            continue
        if r.status_code in (429, 500, 502, 503, 504) and attempt < 5:
            time.sleep(6 * attempt)
            continue
        if r.status_code == 400 and ("unevaluated" in r.text or "not allowed" in r.text):
            bad = [k for k in re.findall(r"'/(\w+)'", r.text) if k in body and k != "prompt"]
            if bad:  # parameter ditolak -> tukar nama (steps <-> num_steps) atau buang
                for k in bad:
                    v = body.pop(k)
                    alt = {"num_steps": "steps", "steps": "num_steps"}.get(k)
                    if alt and k not in tried and alt not in body:
                        body[alt] = v
                    tried.add(k)
                continue
        break
    ctype = r.headers.get("content-type", "")
    if r.status_code == 200 and ctype.startswith("image/"):
        data = r.content
    else:
        try:
            j = r.json()
        except Exception:
            raise AIError(f"Cloudflare error {r.status_code}: {r.text[:200]}")
        if r.status_code != 200 or not j.get("success", True):
            errs = j.get("errors") or []
            msg = "; ".join(str(e.get("message", e)) for e in errs) or r.text[:200]
            if r.status_code in (401, 403):
                msg += " → cek API Token (butuh izin Workers AI) dan Account ID."
            if "3030" in msg or "nsfw" in msg.lower():
                msg += " → prompt ditolak filter, ubah deskripsi adegan."
            raise AIError(f"Cloudflare error {r.status_code}: {msg}")
        res = j.get("result")
        b64 = res.get("image") if isinstance(res, dict) else res
        if not b64:
            raise AIError("Cloudflare tidak mengembalikan gambar.")
        data = base64.b64decode(b64)
    try:
        return Image.open(io.BytesIO(data)).convert("RGB")
    except Exception:
        raise AIError("Data gambar dari Cloudflare tidak bisa dibaca.")


# ----------------------------------------------------------------------------
# Generator gambar: Gemini "Nano Banana"
# ----------------------------------------------------------------------------
def gemini_list_models(key, only_image=False):
    r = requests.get("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200",
                     headers={"x-goog-api-key": key}, timeout=30)
    if r.status_code != 200:
        raise AIError(f"Gagal ambil daftar model ({r.status_code})")
    ids = [m["name"].split("/", 1)[1] for m in r.json().get("models", [])
           if "generateContent" in m.get("supportedGenerationMethods", [])]
    if only_image:
        ids = [i for i in ids if "image" in i or "banana" in i]
    return ids


def pick_image_model(ids):
    for pref in ("banana-2.1", "3.1-flash-image", "banana-2", "flash-image", "3-pro-image", "image"):
        for i in ids:
            if pref in i and "lite" not in i:
                return i
    return ids[0] if ids else None


def _jpeg_b64(im, side=1024):
    im = im.copy()
    im.thumbnail((side, side))
    buf = io.BytesIO()
    im.convert("RGB").save(buf, "JPEG", quality=88)
    return base64.b64encode(buf.getvalue()).decode()


def gemini_image(S, prompt, refs=None, _retry=False):
    """Nano Banana via Gemini API. refs = daftar PIL.Image acuan tokoh/gaya. Mengembalikan PIL.Image."""
    key = S["providers"]["gemini"].get("key", "").strip()
    if not key:
        raise AIError("API key Gemini belum diisi di ⚙ Pengaturan (dipakai juga untuk Nano Banana).")
    model = (S.get("gimg") or {}).get("model", "").strip() or "gemini-nano-banana-2.1"
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
    parts = []
    text = prompt
    if refs:
        for im in refs[:2]:
            parts.append({"inline_data": {"mime_type": "image/jpeg", "data": _jpeg_b64(im)}})
        text = ("The attached reference image(s) show the recurring characters and the exact art style. Keep the same "
                "characters (face, hair, clothes, colors) and EXACTLY the same art style, line quality and palette. "
                "Draw this NEW scene (do not copy the reference composition): " + prompt)
    parts.append({"text": text})
    body = {"contents": [{"role": "user", "parts": parts}],
            "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": "9:16"}}}
    r, attempt = None, 0
    while attempt < 6:
        attempt += 1
        try:
            r = requests.post(url, json=body, headers={"x-goog-api-key": key}, timeout=240)
        except requests.RequestException as e:
            if attempt >= 4:
                raise AIError(f"Koneksi ke Gemini gagal: {e}")
            time.sleep(4)
            continue
        if r.status_code in (429, 500, 502, 503, 504) and attempt < 4:
            time.sleep(7 * attempt)
            continue
        low = r.text.lower()
        if r.status_code == 400 and "modalit" in low and body["generationConfig"]["responseModalities"] == ["IMAGE"]:
            body["generationConfig"]["responseModalities"] = ["TEXT", "IMAGE"]
            continue
        if r.status_code == 400 and ("imageconfig" in low or "aspect" in low) and "imageConfig" in body["generationConfig"]:
            body["generationConfig"].pop("imageConfig")
            continue
        break
    try:
        j = r.json()
    except Exception:
        raise AIError(f"Gemini error {r.status_code}: {r.text[:200]}")
    if r.status_code != 200:
        msg = (j.get("error") or {}).get("message", r.text[:250]) if isinstance(j, dict) else r.text[:250]
        if r.status_code in (404, 400) and not _retry and ("not found" in msg.lower() or "not supported" in msg.lower()):
            try:
                new = pick_image_model(gemini_list_models(key, True))
            except Exception:
                new = None
            if new and new != model:  # model tidak ada -> pakai model gambar yang tersedia di akunmu
                cur = load_settings()
                cur["gimg"]["model"] = new
                save_settings(cur)
                S.setdefault("gimg", {})["model"] = new
                return gemini_image(S, prompt, refs, True)
        hint = ""
        if r.status_code == 429:
            hint = " → kuota/batas permintaan habis. Model gambar Gemini bisa butuh billing aktif; cek di Google AI Studio."
        elif r.status_code in (403, 404):
            hint = " → cek API key & ketersediaan model. Di ⚙ Pengaturan tekan 'Cek model gambar'."
        raise AIError(f"Gemini error {r.status_code}: {msg}{hint}")
    for cand in j.get("candidates") or []:
        for p in (cand.get("content") or {}).get("parts") or []:
            blob = p.get("inlineData") or p.get("inline_data")
            if blob and blob.get("data"):
                try:
                    return Image.open(io.BytesIO(base64.b64decode(blob["data"]))).convert("RGB")
                except Exception:
                    raise AIError("Data gambar dari Gemini tidak bisa dibaca.")
    why = (j.get("promptFeedback") or {}).get("blockReason") or \
          ((j.get("candidates") or [{}])[0].get("finishReason")) or "tanpa gambar"
    txt = " ".join(p.get("text", "") for c in (j.get("candidates") or [])
                   for p in (c.get("content") or {}).get("parts") or [] if p.get("text"))[:160]
    raise AIError(f"Gemini tidak mengembalikan gambar ({why}). {txt}".strip())


def generate_image(S, prompt, seed=None, refs=None):
    """Pilih penyedia gambar sesuai pengaturan; batasi ukuran agar render tetap ringan."""
    if S.get("image_provider") == "gemini":
        im = gemini_image(S, prompt, refs)
    else:
        im = cf_generate(S, prompt, seed)
    im.thumbnail((1792, 1792))
    return im


# ----------------------------------------------------------------------------
# Konstanta kreatif
# ----------------------------------------------------------------------------
THEMES = {
    "dongeng":     {"label": "Dongeng",      "bg1": "#1F1544", "bg2": "#4B2E83", "accent": "#FFD166", "fx": "stars"},
    "petualangan": {"label": "Petualangan",  "bg1": "#0B3B2E", "bg2": "#1F7A5C", "accent": "#FFB347", "fx": "dust"},
    "misteri":     {"label": "Misteri",      "bg1": "#0B1020", "bg2": "#2A2F57", "accent": "#7DF9E3", "fx": "dust"},
    "horor":       {"label": "Horor",        "bg1": "#120808", "bg2": "#3B0D0D", "accent": "#FF4D4D", "fx": "dust"},
    "romansa":     {"label": "Romansa",      "bg1": "#3A1030", "bg2": "#8A2D63", "accent": "#FFB3CF", "fx": "petals"},
    "komedi":      {"label": "Komedi",       "bg1": "#123A7A", "bg2": "#2F6FDE", "accent": "#FFE14D", "fx": "bubbles"},
    "scifi":       {"label": "Sci-Fi",       "bg1": "#050B24", "bg2": "#12306B", "accent": "#38E8FF", "fx": "stars"},
    "inspiratif":  {"label": "Inspiratif",   "bg1": "#3B1A0A", "bg2": "#B5532B", "accent": "#FFD68A", "fx": "sparks"},
    "melankolis":  {"label": "Melankolis",   "bg1": "#0F1B2B", "bg2": "#34506E", "accent": "#BFD9F2", "fx": "snow"},
    "sejarah":     {"label": "Sejarah",      "bg1": "#2A1D10", "bg2": "#6B4A28", "accent": "#F2C879", "fx": "dust"},
}

IMG_STYLES = {
    "sketch": {"label": "Sketsa pensil", "prompt":
        "hand-drawn pencil sketch illustration, graphite linework on cream textured paper, loose crosshatching "
        "shading, minimal soft muted watercolor accents, consistent line weight, storyboard style"},
    "cartoon2d": {"label": "Kartun 2D", "prompt":
        "2D cartoon illustration, flat colors, bold clean outlines, soft cel shading, expressive characters, "
        "vibrant harmonious palette, children's animation style"},
    "storybook": {"label": "Buku dongeng cat air", "prompt":
        "whimsical watercolor children's storybook illustration, soft brush textures, warm gentle palette, "
        "painterly, hand-painted look"},
    "comic": {"label": "Komik tinta", "prompt":
        "graphic novel ink illustration, bold black ink lines, halftone shading, dramatic lighting, "
        "limited color palette"},
    "papercut": {"label": "Potongan kertas", "prompt":
        "layered paper-cut diorama illustration, handmade craft paper textures, soft drop shadows, depth layers, "
        "muted pastel palette"},
    "flat": {"label": "Vektor flat modern", "prompt":
        "modern flat vector illustration, geometric shapes, minimal detail, smooth gradients, "
        "harmonious limited palette"},
    "anime": {"label": "Ilustrasi ala anime", "prompt":
        "anime-inspired cinematic illustration, soft lighting, detailed painted backgrounds, clean linework, "
        "gentle color grading"},
    "noir": {"label": "Tinta noir hitam-putih", "prompt":
        "monochrome noir ink wash illustration, high contrast, deep shadows, moody atmosphere, grainy paper texture"},
}

TRANSITIONS = ["fade", "fadeblack", "fadewhite", "dissolve", "slideleft", "slideright", "slideup", "slidedown",
               "wipeleft", "wiperight", "wipeup", "wipedown", "circleopen", "circleclose", "radial",
               "smoothleft", "smoothright", "pixelize", "zoomin", "horzopen", "vertopen", "diagtl",
               "hlslice", "squeezeh"]
TR_ROTATE = ["fade", "slideleft", "circleopen", "dissolve", "wipeup", "smoothright", "zoomin", "radial",
             "slidedown", "pixelize", "horzopen", "fadeblack"]
FX_LIST = ["rain", "snow", "fireflies", "sparkles", "embers", "fog", "rays", "confetti", "hearts", "lightning",
           "stars", "bubbles", "leaves", "speedlines", "ripple", "dust"]
GRADES = ["warm", "cool", "night", "dusk", "mono", "vivid", "none"]
DENSITY = {"normal": 5.0, "padat": 3.5, "sangat": 2.6}
CAMERAS = ["zoom_in", "zoom_out", "pan_left", "pan_right", "pan_up", "pan_down", "diag"]

IDEA_SYS = """Kamu adalah produser konten story telling pendek profesional (TikTok / Reels / Shorts).
Tugas: beri rekomendasi ide cerita yang kuat untuk divisualisasikan sebagai ILUSTRASI bergerak dengan narasi suara.
Syarat ide: orisinal, punya hook di 3 detik pertama, konflik jelas, emosi (kagum / haru / tegang / lucu) dan
akhir yang berkesan (twist, pesan moral, atau pertanyaan). Aman untuk umum, tanpa tokoh publik nyata & merek.
Balas HANYA JSON:
{"ideas":[{"title":"judul singkat","logline":"1-2 kalimat inti cerita","genre":"genre","hook":"kalimat pembuka 3 detik pertama"}]}
Buat tepat 6 ide yang beragam genre dan suasananya."""

PLAN_SYS = """Kamu adalah perancang konten story telling video vertikal 9:16 yang sangat profesional:
penulis naskah + sutradara + art director sekaligus. Buat rancangan LENGKAP dan siap produksi.

ATURAN NASKAH
- Narasi untuk dibacakan satu narator. Kecepatan baca ± 2.5 kata/detik, jadi total kata ≈ durasi target × 2.5.
- Struktur: HOOK kuat (adegan 1, bikin penasaran) -> pengenalan -> konflik naik -> klimaks -> penutup berkesan.
- Kalimat pendek, hidup, visual, mudah diucapkan; hindari paragraf panjang. Gunakan bahasa sesuai permintaan.
- Jumlah adegan & durasi per adegan MENGIKUTI parameter 'Jumlah adegan' dari pengguna. Tiap adegan hanya 1 kalimat
  pendek (±6-12 kata) supaya gambar sering berganti dan cerita terasa dinamis. Jangan menggabung banyak kalimat.
- "headline" = teks layar singkat (maks 6 kata); bungkus 1-2 kata penting dengan tanda * (contoh: "Malam yang *tak terlupa*").

ATURAN VISUAL (art direction)
- Semua gambar harus KONSISTEN: tokoh yang sama, pakaian & ciri yang sama, dunia yang sama, palet warna sama.
- "characters" = daftar tokoh tetap. "look" ditulis dalam BAHASA INGGRIS, sangat spesifik & TETAP
  (umur, rambut, wajah, pakaian + warna, aksesori) agar bisa disalin ke setiap adegan.
- "image_prompt" tiap adegan: BAHASA INGGRIS, 1-3 kalimat: aksi, ekspresi, latar, pencahayaan, sudut kamera,
  komposisi vertikal. JANGAN tulis nama gaya seni di sini (gaya ditambahkan otomatis). Tanpa teks/huruf di gambar.
  Cantumkan nama tokoh yang muncul di field "characters" adegan tersebut.
- "camera" pilih dari: zoom_in, zoom_out, pan_left, pan_right, pan_up, pan_down, diag (sesuai emosi adegan).
- "transition" = transisi dari adegan ini ke adegan berikutnya, pilih BERVARIASI dari daftar:
  %TRANS%  (adegan terakhir boleh "fade").
- "fx" = efek motion graphic animasi yang cocok dengan ISI adegan (maks 2, dari: %FX%). Contoh: hujan->rain,
  badai->rain+lightning, hutan malam->fireflies, ajaib->sparkles, api/perapian->embers, misteri->fog,
  cahaya masuk->rays, perayaan->confetti, cinta->hearts, kejar-kejaran/tegang->speedlines, air->ripple,
  musim gugur->leaves, dingin->snow. Variasikan antar adegan; kosongkan [] jika tidak perlu.
- "grade" = pewarnaan suasana, pilih: %GRADES% (mis. night untuk malam, warm untuk hangat, mono untuk sedih).
- "callout" = teks sangat singkat (angka / kata kunci, maks 3 kata) yang tampil sebagai lencana animasi;
  isi di sekitar 1 dari 3 adegan, selain itu "".
- "theme" pilih satu: %THEMES% (menentukan warna & efek partikel motion graphic).
- "style.key" pilih satu: %STYLES%; "style.palette" = deskripsi palet warna konsisten dalam bahasa Inggris.

Balas HANYA JSON dengan struktur:
{"title":"","logline":"","genre":"","theme":"dongeng","narrator":"arahan suara narator: gaya, tempo, emosi, jeda",
 "style":{"key":"cartoon2d","palette":"warm amber and deep teal palette"},
 "characters":[{"name":"Raka","look":"10-year-old boy, short messy black hair, round glasses, red hoodie, yellow backpack"}],
 "scenes":[{"title":"judul adegan","narration":"teks narasi","headline":"teks *layar*","image_prompt":"...",
   "characters":["Raka"],"camera":"zoom_in","transition":"fade","mood":"tegang","duration":3.5,
   "fx":["fireflies"],"grade":"night","callout":""}]}"""


def hex2rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def words_of(t):
    return len((t or "").split())


def normalize_plan(raw, P, prev=None):
    opts = P.get("opts", {})
    theme = raw.get("theme") if raw.get("theme") in THEMES else "dongeng"
    rs = raw.get("style") if isinstance(raw.get("style"), dict) else {}
    chosen = opts.get("style", "auto")
    key = chosen if chosen in IMG_STYLES else (rs.get("key") if rs.get("key") in IMG_STYLES else "cartoon2d")
    style = {"key": key, "prompt": IMG_STYLES[key]["prompt"], "extra": str(rs.get("palette", ""))[:200]}
    chars = []
    for c in raw.get("characters") or []:
        if isinstance(c, dict) and c.get("name") and c.get("look"):
            chars.append({"name": str(c["name"]).strip(), "look": str(c["look"]).strip()})
    names = {c["name"] for c in chars}
    scenes, prev_tr = [], None
    rot = 0
    for i, s in enumerate(raw.get("scenes") or []):
        if not isinstance(s, dict):
            continue
        narr = str(s.get("narration", "")).strip()
        if not narr:
            continue
        tr = s.get("transition")
        if tr not in TRANSITIONS or tr == prev_tr:
            tr = TR_ROTATE[rot % len(TR_ROTATE)]
            if tr == prev_tr:
                rot += 1
                tr = TR_ROTATE[rot % len(TR_ROTATE)]
        rot += 1
        prev_tr = tr
        cam = s.get("camera") if s.get("camera") in CAMERAS else CAMERAS[i % len(CAMERAS)]
        if scenes and cam == scenes[-1]["camera"]:
            cam = CAMERAS[(CAMERAS.index(cam) + 1 + i) % len(CAMERAS)]
        fxr = s.get("fx") if isinstance(s.get("fx"), list) else [s.get("fx")]
        fx = [f for f in fxr if f in FX_LIST][:2]
        grade = s.get("grade") if s.get("grade") in GRADES else "none"
        try:
            dur = float(s.get("duration"))
        except (TypeError, ValueError):
            dur = 0
        est = max(2.0, words_of(narr) / 2.5 + 0.5)
        scenes.append({
            "id": len(scenes) + 1,
            "title": str(s.get("title") or f"Adegan {len(scenes) + 1}").strip()[:60],
            "narration": narr,
            "headline": str(s.get("headline") or "").strip()[:80],
            "image_prompt": str(s.get("image_prompt") or "").strip(),
            "characters": [n for n in (s.get("characters") or []) if n in names],
            "camera": cam, "transition": tr, "mood": str(s.get("mood") or "")[:30],
            "fx": fx, "grade": grade, "callout": str(s.get("callout") or "").strip()[:24],
            "duration": round(dur if dur >= 1.5 else est, 1),
        })
    if not scenes:
        raise AIError("AI tidak menghasilkan adegan. Coba ulangi.")
    plan = {"title": str(raw.get("title") or "Cerita tanpa judul")[:90], "logline": str(raw.get("logline") or ""),
            "genre": str(raw.get("genre") or ""), "theme": theme, "narrator": str(raw.get("narrator") or ""),
            "style": style, "characters": chars, "scenes": scenes}
    if prev:  # pertahankan gaya hasil edit pengguna + media yang prompt/narasinya tidak berubah
        plan["style"] = prev.get("style", style)
        img_by_prompt = {s["image_prompt"]: s["image"] for s in prev["scenes"] if s.get("image")}
        aud_by_text = {s["narration"]: s for s in prev["scenes"] if s.get("audio")}
        for s in plan["scenes"]:
            if s["image_prompt"] in img_by_prompt:
                s["image"] = img_by_prompt[s["image_prompt"]]
            if s["narration"] in aud_by_text:
                s["audio"] = aud_by_text[s["narration"]]["audio"]
    return plan


def final_prompt(plan, sc):
    st = plan["style"]
    looks = [f"{c['name']}: {c['look']}" for c in plan["characters"] if c["name"] in sc.get("characters", [])]
    parts = [st["prompt"], sc.get("image_prompt", "")]
    if looks:
        parts.append("Characters (keep their appearance identical in every scene) - " + "; ".join(looks))
    if st.get("extra"):
        parts.append(st["extra"])
    parts.append("vertical composition, single clear scene, no text, no letters, no watermark")
    return ". ".join(p.strip().rstrip(".") for p in parts if p and p.strip())[:1900]


# ----------------------------------------------------------------------------
# Proyek
# ----------------------------------------------------------------------------
def pdir(pid):
    if not re.fullmatch(r"[a-f0-9]{6,32}", pid or ""):
        abort(404)
    return PROJ / pid


def load_project(pid):
    f = pdir(pid) / "project.json"
    if not f.exists():
        abort(404)
    return json.loads(f.read_text("utf-8"))


def save_project(P):
    with LOCK:
        f = pdir(P["id"]) / "project.json"
        tmp = f.with_suffix(".tmp")
        tmp.write_text(json.dumps(P, ensure_ascii=False, indent=1), "utf-8")
        tmp.replace(f)


def project_view(P):
    P = json.loads(json.dumps(P))
    if P.get("plan"):
        for s in P["plan"]["scenes"]:
            s["final_prompt"] = final_prompt(P["plan"], s)
            a = s.get("audio")
            s["has_audio"] = bool(a and (pdir(P["id"]) / "media" / a).exists())
            im = s.get("image")
            if im and not (pdir(P["id"]) / "img" / im).exists():
                s.pop("image", None)
    return P


def err(msg, code=400):
    return jsonify({"error": msg}), code


def media_duration(path):
    try:
        r = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of",
                            "default=nw=1:nk=1", str(path)], capture_output=True, text=True, timeout=60)
        return float(r.stdout.strip())
    except Exception:
        return 0.0


def speech_weights(text):
    ws = text.split()
    out = []
    for w in ws:
        x = len(w) + 2
        if w[-1:] in ".?!…":
            x += 7
        elif w[-1:] in ",;:":
            x += 3
        out.append(x)
    return ws, out


def detect_silences(path):
    r = subprocess.run(["ffmpeg", "-hide_banner", "-nostats", "-i", str(path), "-af",
                        "silencedetect=noise=-32dB:d=0.28", "-f", "null", "-"],
                       capture_output=True, text=True, timeout=600)
    st = [float(x) for x in re.findall(r"silence_start:\s*(-?[\d.]+)", r.stderr)]
    en = [float(x) for x in re.findall(r"silence_end:\s*([\d.]+)", r.stderr)]
    return [((a + b) / 2, b - a) for a, b in zip(st, en) if b - a > 0.2]


def split_full_audio(P):
    """Bagi satu file narasi penuh ke tiap adegan: proporsional jumlah huruf, lalu 'tempel' ke jeda/hening terdekat."""
    full = pdir(P["id"]) / "media" / P["full_audio"]
    D = media_duration(full)
    if D <= 0:
        raise AIError("File audio tidak terbaca (pastikan ffmpeg terpasang).")
    scenes = P["plan"]["scenes"]
    w = [max(1, sum(speech_weights(s["narration"])[1])) for s in scenes]
    tot = sum(w)
    sil = detect_silences(full)
    bounds, acc, prev = [0.0], 0, 0.0
    for k in range(len(scenes) - 1):
        acc += w[k]
        target = D * acc / tot
        win = max(1.5, 0.35 * D * w[k] / tot)
        best, score = target, 1e9
        for m, ln in sil:
            dist = abs(m - target)
            if dist <= win:
                sc_ = dist / win - 0.5 * min(ln, 1.0)
                if sc_ < score:
                    best, score = m, sc_
        best = max(best, prev + 1.2)
        best = min(best, D - 1.2 * (len(scenes) - 1 - k))
        bounds.append(best)
        prev = best
    bounds.append(D)
    for i, s in enumerate(scenes):
        s["acut"] = {"start": round(bounds[i], 2), "dur": round(bounds[i + 1] - bounds[i], 2)}
    return P


# ----------------------------------------------------------------------------
# Font & sprite
# ----------------------------------------------------------------------------
def find_font(role="body"):
    """Urutan: data/font_title.ttf (khusus judul) -> data/font.ttf -> font sistem."""
    cands = [DATA / "font.ttf", DATA / "font.otf"]
    if role == "title":
        cands = [DATA / "font_title.ttf", DATA / "font_title.otf"] + cands
    cands += ["/usr/share/fonts/truetype/google-fonts/Poppins-Bold.ttf",
              "/system/fonts/Roboto-Bold.ttf", "/system/fonts/Roboto-Black.ttf", "/system/fonts/DroidSans-Bold.ttf",
              "/system/fonts/NotoSans-Bold.ttf",
              "/data/data/com.termux/files/usr/share/fonts/TTF/DejaVuSans-Bold.ttf",
              "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
              "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
              "/usr/share/fonts/TTF/DejaVuSans-Bold.ttf", "/Library/Fonts/Arial Bold.ttf",
              "C:/Windows/Fonts/arialbd.ttf"]
    for c in cands:
        if Path(c).exists():
            return str(c)
    for root in ("/system/fonts", "/usr/share/fonts"):
        for p in Path(root).rglob("*Bold*.ttf") if Path(root).exists() else []:
            return str(p)
    return None


FONT_PATHS = {}
FONT_CACHE = {}


def get_font(size, role="body"):
    """role: "title" untuk judul, "body" untuk caption/lencana. Font variabel otomatis diset ke ketebalan STYLE."""
    if role not in FONT_PATHS:
        FONT_PATHS[role] = find_font(role) or ""
    path, size = FONT_PATHS[role], max(8, int(size))
    wt = STYLE["title_weight"] if role == "title" else STYLE["body_weight"]
    key = (path, size, wt)
    if key in FONT_CACHE:
        return FONT_CACHE[key]
    try:
        if path:
            f = ImageFont.truetype(path, size)
            try:
                axes = f.get_variation_axes()
                f.set_variation_by_axes([max(a["minimum"], min(a["maximum"], wt))
                                         if str(a.get("name")).strip("b'\"") == "Weight" else a["default"]
                                         for a in axes])
            except Exception:
                pass
        else:
            f = ImageFont.load_default(size)
    except Exception:
        f = ImageFont.load_default()
    FONT_CACHE[key] = f
    return f


def text_sprite(txt, font, fill, stroke=0, pad=None, shadow=0, tight=False):
    """Sprite teks. Mode default memakai garis dasar (baseline) yang sama untuk semua kata, jadi kata-kata
    dalam satu baris tidak naik-turun. tight=True = kotak pas mengikuti tinta (untuk pill/brand)."""
    pad = (stroke + 4) if pad is None else pad
    if shadow:
        pad += int(shadow * 1.6)
    if tight:
        l, t, r, b = font.getbbox(txt, stroke_width=stroke)
        w, h = r - l + 2 * pad, b - t + 2 * pad
        ox, oy, anc = pad - l, pad - t, "la"
    else:
        asc, desc = font.getmetrics()
        l, _, r, _ = font.getbbox(txt, stroke_width=stroke, anchor="ls")
        w, h = r - l + 2 * pad, asc + desc + 2 * pad
        ox, oy, anc = pad - l, pad + asc, "ls"
    w, h = max(1, w), max(1, h)
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    if shadow:
        sm = Image.new("L", (w, h), 0)
        ImageDraw.Draw(sm).text((ox, oy + int(shadow * 0.6)), txt, font=font, fill=255, anchor=anc, stroke_width=stroke)
        sm = sm.filter(ImageFilter.GaussianBlur(shadow)).point(lambda v: int(v * 0.8))
        shim = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        shim.putalpha(sm)
        im.alpha_composite(shim)
    ImageDraw.Draw(im).text((ox, oy), txt, font=font, fill=fill, stroke_width=stroke,
                            stroke_fill=(0, 0, 0, 235) if stroke else None, anchor=anc)
    return im


def put(fr, sp, x, y, a=1.0):
    if a <= 0.01:
        return
    if a < 0.99:
        m = sp.getchannel("A").point(lambda v: int(v * a))
        fr.paste(sp, (int(x), int(y)), m)
    else:
        fr.paste(sp, (int(x), int(y)), sp)


def ease_out(u):
    u = min(1, max(0, u))
    return 1 - (1 - u) ** 3


def ease_back(u):
    u = min(1, max(0, u))
    c = 1.70158
    return 1 + (c + 1) * (u - 1) ** 3 + c * (u - 1) ** 2


_GLOW = {}


def glow_sprite(color, size, alpha=1.0):
    key = (tuple(color), size, round(alpha, 2))
    if key not in _GLOW:
        g = Image.radial_gradient("L").resize((size, size), Image.BILINEAR)
        m = g.point(lambda v: int(((255 - v) / 255.0) ** 2 * 255 * alpha))
        sp = Image.new("RGBA", (size, size), tuple(color) + (255,))
        sp.putalpha(m)
        _GLOW[key] = sp
    return _GLOW[key]


def apply_grade(im, g):
    if g == "warm":
        im = Image.blend(ImageEnhance.Color(im).enhance(1.12), Image.new("RGB", im.size, (255, 170, 90)), 0.13)
    elif g == "cool":
        im = Image.blend(im, Image.new("RGB", im.size, (90, 150, 255)), 0.13)
    elif g == "night":
        im = ImageEnhance.Brightness(im).enhance(0.82)
        im = Image.blend(im, Image.new("RGB", im.size, (35, 55, 140)), 0.24)
    elif g == "dusk":
        im = Image.blend(ImageEnhance.Contrast(im).enhance(1.06), Image.new("RGB", im.size, (255, 110, 130)), 0.15)
    elif g == "mono":
        im = Image.blend(ImageEnhance.Color(im).enhance(0.12), Image.new("RGB", im.size, (205, 190, 165)), 0.12)
    elif g == "vivid":
        im = ImageEnhance.Contrast(ImageEnhance.Color(im).enhance(1.28)).enhance(1.07)
    return im


FX_COUNT = {"rain": 70, "snow": 46, "fireflies": 22, "sparkles": 24, "embers": 34, "confetti": 42,
            "hearts": 14, "bubbles": 18, "leaves": 16, "speedlines": 28, "dust": 28, "stars": 26}
CONF_COL = [(255, 99, 132), (255, 205, 86), (54, 162, 235), (75, 192, 192), (153, 102, 255), (255, 159, 64)]
LEAF_COL = [(222, 122, 42), (184, 92, 32), (126, 156, 52), (240, 180, 60)]
HEART_PTS = [(16 * math.sin(a) ** 3 / 17.0,
              -(13 * math.cos(a) - 5 * math.cos(2 * a) - 2 * math.cos(3 * a) - math.cos(4 * a)) / 17.0)
             for a in [i * math.pi * 2 / 28 for i in range(28)]]


# ----------------------------------------------------------------------------
# Renderer motion graphic
# ----------------------------------------------------------------------------
class Renderer:
    def __init__(self, theme, W, H, fps, brand, layout, n_scenes, title="", genre="", outro=("TAMAT", "")):
        self.th, self.W, self.H, self.fps = theme, W, H, fps
        self.k = k = W / 720.0
        self.accent = hex2rgb(theme["accent"])
        self.c1, self.c2 = hex2rgb(theme["bg1"]), hex2rgb(theme["bg2"])
        self.brand, self.layout, self.n = brand, layout, n_scenes
        self.title, self.genre, self.outro = title, genre, outro
        self.f_cap = get_font(int(50 * k))
        self.f_chip = get_font(int(23 * k))
        self.cap_h1 = int(self.f_cap.size * 1.28) + 2 * int(22 * k)  # tinggi kotak caption 1 baris
        self.cw = int(W * 0.88)
        self.ch = min(int(self.cw * 1.2), int(H * 0.52))
        self.cx, self.cy = (W - self.cw) // 2, int(H * 0.2)
        rad, ss = int(34 * k), 3
        m = Image.new("L", (self.cw * ss, self.ch * ss), 0)
        ImageDraw.Draw(m).rounded_rectangle((0, 0, self.cw * ss - 1, self.ch * ss - 1), rad * ss, fill=255)
        self.cmask = m.resize((self.cw, self.ch), Image.LANCZOS)
        b = int(5 * k)
        bm = Image.new("L", ((self.cw + 2 * b) * ss, (self.ch + 2 * b) * ss), 0)
        ImageDraw.Draw(bm).rounded_rectangle((0, 0, bm.width - 1, bm.height - 1), (rad + b) * ss, fill=255)
        bm = bm.resize((self.cw + 2 * b, self.ch + 2 * b), Image.LANCZOS)
        self.border = Image.new("RGBA", bm.size, self.accent + (255,))
        self.border.putalpha(bm)
        self.bw = b
        sh = Image.new("L", (self.cw + 120, self.ch + 120), 0)
        ImageDraw.Draw(sh).rounded_rectangle((60, 70, 60 + self.cw, 70 + self.ch), rad, fill=150)
        sh = sh.filter(ImageFilter.GaussianBlur(22 * k))
        self.shadow = Image.new("RGBA", sh.size, (0, 0, 0, 255))
        self.shadow.putalpha(sh)
        col = Image.new("L", (1, H))
        px = col.load()
        for y in range(H):
            v = y / H
            px[0, y] = int(min(255, max(175 * max(0, 1 - v / 0.30), 190 * (max(0, (v - 0.5) / 0.5) ** 1.3))))
        self.shade = col.resize((W, H))
        self.black = Image.new("RGB", (W, H), (0, 0, 0))
        self.white = Image.new("RGB", (W, H), (255, 255, 255))
        g = Image.new("RGB", (1, H))
        gp = g.load()
        for y in range(H):
            t = y / (H - 1)
            gp[0, y] = tuple(int(self.c1[i] + (self.c2[i] - self.c1[i]) * t) for i in range(3))
        self.introbg = g.resize((W, H))
        band = Image.new("L", (self.cw * 3, self.ch), 0)
        bw_ = int(self.cw * 0.22)
        x0 = int(self.cw * 1.5 - bw_ / 2)
        ImageDraw.Draw(band).polygon([(x0, 0), (x0 + bw_, 0), (x0 + bw_ - int(self.ch * .3), self.ch),
                                      (x0 - int(self.ch * .3), self.ch)], fill=110)
        self.band = band.filter(ImageFilter.GaussianBlur(14 * k))
        fg = Image.new("L", (W * 2, H), 0)
        fd = ImageDraw.Draw(fg)
        rnd = random.Random(5)
        for _ in range(16):
            cx_, cy_ = rnd.randint(0, W * 2), rnd.randint(int(H * .45), H)
            rx, ry = rnd.randint(int(W * .25), int(W * .6)), rnd.randint(int(H * .05), int(H * .13))
            fd.ellipse((cx_ - rx, cy_ - ry, cx_ + rx, cy_ + ry), fill=rnd.randint(40, 80))
        self.fog = fg.filter(ImageFilter.GaussianBlur(50 * k))
        self.fogc = Image.new("RGB", (W, H), (225, 232, 245))
        rw = int(W * 1.5)
        ry_ = Image.new("L", (rw, H), 0)
        rd = ImageDraw.Draw(ry_)
        for i in range(6):
            xs = int(rw * (0.05 + i * 0.17))
            rd.polygon([(xs, 0), (xs + int(W * .08), 0), (xs + int(W * .55), H), (xs + int(W * .3), H)],
                       fill=70 + (i % 3) * 18)
        ry_ = ry_.filter(ImageFilter.GaussianBlur(26 * k))
        self.rays = [ry_.point(lambda v, q=q: int(v * q / 6)) for q in range(1, 7)]
        self.rayc = Image.new("RGB", (W, H), (255, 240, 200))
        self.grain = [Image.effect_noise((W, H), 70).point(lambda v: min(34, abs(v - 128) // 3)) for _ in range(4)]
        self.grainc = Image.new("RGB", (W, H), (210, 210, 210))

    def layout_words(self, text, sizes, maxw, y, anchor="top", maxlines=2, stroke=6, plain=False,
                     align="center", x0=0, shadow=0, role="title"):
        """Susun teks per kata. y = sisi atas huruf kapital baris pertama. Mengembalikan (sprite, (y_bawah, lebar))."""
        k, W = self.k, self.W
        toks, hl = [], False
        for part in re.split(r"(\*)", text or ""):
            if part == "*":
                hl = not hl
            else:
                toks += [(w, hl and not plain) for w in part.split()]
        if not toks:
            return [], (y, 0)
        for fs in sizes:
            f = get_font(int(fs * k), role)
            sp_w = f.getlength(" ")
            lines, cur, cw_ = [], [], 0
            for w, h in toks:
                wl = f.getlength(w)
                if cur and cw_ + sp_w + wl > maxw:
                    lines.append(cur)
                    cur, cw_ = [], 0
                cur.append((w, h, wl))
                cw_ += wl + (sp_w if len(cur) > 1 else 0)
            lines.append(cur)
            if len(lines) <= maxlines:
                break
        lh = int(fs * k * 1.22)
        st, sh = int(stroke * k), int(shadow * k)
        pad = st + 4 + (int(sh * 1.6) if sh else 0)
        asc, _ = f.getmetrics()
        cap = -f.getbbox("H", anchor="ls")[1]
        top_off = pad + asc - cap
        if anchor == "center":
            y = y - lh * len(lines) / 2
        y_end = y + (len(lines) - 1) * lh + cap + int(0.30 * fs * k)
        out, idx, widest = [], 0, 0
        for ln in lines:
            total = sum(w[2] for w in ln) + sp_w * (len(ln) - 1)
            widest = max(widest, total)
            x = (W - total) / 2 if align == "center" else x0
            for w, h, wl in ln:
                spr = text_sprite(w, f, self.accent + (255,) if h else (255, 255, 255, 255), stroke=st, shadow=sh)
                out.append((spr, x - pad, y - top_off, idx))
                x += wl + sp_w
                idx += 1
            y += lh
        return out, (y_end, widest)

    def pill(self, txt, fill=(0, 0, 0, 140)):
        k = self.k
        sp = text_sprite(txt, self.f_chip, (255, 255, 255, 255), 0, pad=int(12 * k), tight=True)
        bg = Image.new("RGBA", sp.size, (0, 0, 0, 0))
        ImageDraw.Draw(bg).rounded_rectangle((0, 0, sp.width - 1, sp.height - 1), sp.height // 2, fill=fill,
                                             outline=self.accent + (255,), width=max(2, int(2 * k)))
        bg.alpha_composite(sp)
        return bg

    def badge(self, text):
        k = self.k
        words = text.split()
        lines = [text] if len(text) <= 9 or len(words) < 2 else [" ".join(words[:(len(words) + 1) // 2]),
                                                                   " ".join(words[(len(words) + 1) // 2:])]
        f = get_font(int((34 if len(lines) == 1 else 28) * k))
        tw = max(f.getlength(x) for x in lines)
        R = int(max(tw / 2 + 26 * k, 62 * k))
        S = R * 2 + 16
        im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        pts = []
        n = 14
        for i in range(n * 2):
            a = math.pi * i / n
            r = R if i % 2 == 0 else R * 0.84
            pts.append((S / 2 + r * math.cos(a), S / 2 + r * math.sin(a)))
        d.polygon(pts, fill=self.accent + (255,))
        d.line(pts + [pts[0]], fill=(255, 255, 255, 255), width=max(2, int(3 * k)))
        lh = f.size * 1.15
        y0 = S / 2 - lh * (len(lines) - 1) / 2
        for i, ln in enumerate(lines):
            d.text((S / 2, y0 + i * lh), ln, font=f, fill=(22, 22, 48, 255), anchor="mm")
        return im.rotate(9, resample=Image.BICUBIC)

    def prepare(self, sc, si, d, clip_len, img, vo0, vo1, lead=0.0, tail=0.0, tr_in=0.0, tr_out=0.0):
        W, H, k = self.W, self.H, self.k
        fxs = [f for f in (sc.get("fx") or []) if f in FX_COUNT or f in ("fog", "rays", "lightning", "ripple")]
        P = {"si": si, "d": d, "clip_len": clip_len, "cam": sc.get("camera", "zoom_in"), "lead": lead, "tail": tail,
             "fxs": fxs, "amb": self.th["fx"] if self.th["fx"] not in fxs else None,
             "tr_in": tr_in, "tr_out": tr_out}
        img = apply_grade(img, sc.get("grade", "none"))
        ar = img.height / img.width
        mode = self.layout if self.layout in ("full", "frame") else ("full" if ar >= 1.45 else "frame")
        P["mode"] = mode
        tw, th = (W, H) if mode == "full" else (self.cw, self.ch)
        s = min(3.0, max(0.3, max(tw / img.width, th / img.height) * 1.3))
        P["src"] = img.resize((int(img.width * s) + 1, int(img.height * s) + 1), Image.LANCZOS)
        P["tw"], P["th"] = tw, th
        if mode == "frame":
            sm = img.copy()
            BW, BH = int(W * 1.14), int(H * 1.14)
            sc_ = max((BW // 4) / sm.width, (BH // 4) / sm.height)
            sm = sm.resize((int(sm.width * sc_) + 1, int(sm.height * sc_) + 1), Image.BILINEAR)
            l, t = (sm.width - BW // 4) // 2, (sm.height - BH // 4) // 2
            sm = sm.crop((l, t, l + BW // 4, t + BH // 4)).filter(ImageFilter.GaussianBlur(7))
            bg = sm.resize((BW, BH), Image.BICUBIC)
            P["bg"] = Image.blend(bg, Image.new("RGB", (BW, BH), self.c1), 0.55)
        rnd = random.Random(si * 131 + 7)
        P["fxd"] = {}
        for name in set(fxs + ([P["amb"]] if P["amb"] else [])):
            if name in FX_COUNT:
                P["fxd"][name] = [dict(x=rnd.random(), y=rnd.random(), sp=rnd.uniform(.03, .1), sz=rnd.uniform(.6, 1.6),
                                       ph=rnd.uniform(0, 6.28), a=rnd.randint(70, 190), c=rnd.randint(0, 5))
                                  for _ in range(FX_COUNT[name])]
        P["flash"] = sorted(rnd.uniform(0.5, max(1.0, d - 0.8)) for _ in range(3)) if "lightning" in fxs else []
        P["shake"] = 1.0 if ("lightning" in fxs or "speedlines" in fxs) else 0.0
        P["head_x"] = int(W * STYLE["title_x"])
        head, (hy, hw) = self.layout_words(sc.get("headline", ""), STYLE["title_sizes"], W * STYLE["title_w"],
                                           H * STYLE["title_y"], "top", STYLE["title_lines"], 4, False,
                                           "left", P["head_x"], 6)
        P["head"], P["head_ul"] = head, (hy, hw)
        P["caps"] = self.build_captions(sc.get("narration", ""), lead + vo0, lead + vo1)
        P["badge"] = self.badge(sc["callout"]) if sc.get("callout") else None
        P["spr"] = {}
        if lead:
            P["intro"], (iy, iw) = self.layout_words(self.title, (96, 84, 72, 60, 52), W * 0.84, H * 0.43,
                                                     "center", 3, 7, True, shadow=6)
            P["intro_ul"] = (iy, iw)
            P["intro_pill"] = self.pill((self.genre or "CERITA").upper()[:28])
        if tail:
            P["outro"], (oy, ow) = self.layout_words(self.outro[0], (112, 96, 80), W * 0.84, H * 0.40, "center", 2, 7, True)
            P["outro_ul"] = (oy, ow)
            P["outro_pill"] = self.pill(self.outro[1][:40]) if self.outro[1] else None
        return P

    def build_captions(self, text, t0, t1):
        ws, wt = speech_weights(text)
        if not ws:
            return []
        tot = float(sum(wt))
        times, acc = [], 0.0
        for w in wt:
            times.append((t0 + (t1 - t0) * acc / tot, t0 + (t1 - t0) * (acc + w) / tot))
            acc += w
        chunks, cur, chars = [], [], 0
        for i, w in enumerate(ws):
            cur.append(i)
            chars += len(w) + 1
            if len(cur) >= 5 or chars >= 26 or w[-1:] in ".?!…":
                chunks.append(cur)
                cur, chars = [], 0
        if cur:
            chunks.append(cur)
        out = []
        for j, ch in enumerate(chunks):
            stop = times[chunks[j + 1][0]][0] if j + 1 < len(chunks) else t1 + 0.3
            out.append({"words": [ws[i] for i in ch], "wt": [times[i] for i in ch], "t0": times[ch[0]][0], "t1": stop})
        return out

    def caption_sprite(self, P, ci, active):
        c, f = P["caps"][ci], self.f_cap
        mode = STYLE["cap_hl"]
        if mode == "none":
            active = -1
        elif mode == "key":  # sorot kata penting terakhir; kata sambung tidak ikut menyala
            while active >= 0 and (len(c["words"][active]) <= 2 or
                                   re.sub(r"\W", "", c["words"][active]).lower() in STOPWORDS):
                active -= 1
        key = (ci, active)
        if key in P["spr"]:
            return P["spr"][key]
        k, W = self.k, self.W
        sp_w = f.getlength(" ")
        lines, cur, cw_ = [], [], 0
        for n, w in enumerate(c["words"]):
            wl = f.getlength(w)
            if cur and cw_ + sp_w + wl > W * 0.84:
                lines.append(cur)
                cur, cw_ = [], 0
            cur.append((n, w, wl))
            cw_ += wl + (sp_w if len(cur) > 1 else 0)
        lines.append(cur)
        lh, pad = int(f.size * 1.28), int(22 * k)
        wmax = max(sum(x[2] for x in ln) + sp_w * (len(ln) - 1) for ln in lines)
        bw = max(int(wmax + 2 * pad + 8), int(W * STYLE["cap_min_w"]))
        im = Image.new("RGBA", (bw, lh * len(lines) + 2 * pad), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        d.rounded_rectangle((0, 0, im.width - 1, im.height - 1), int(26 * k), fill=(8, 10, 24, 155))
        y = pad
        for ln in lines:
            total = sum(x[2] for x in ln) + sp_w * (len(ln) - 1)
            x = (im.width - total) / 2
            for n, w, wl in ln:
                col = self.accent + (255,) if n == active else (255, 255, 255, 255)
                d.text((x, y), w, font=f, fill=col, stroke_width=int(3 * k), stroke_fill=(0, 0, 0, 220))
                x += wl + sp_w
            y += lh
        P["spr"][key] = im
        return im

    def window(self, P, t):
        sw, sh = P["src"].size
        ta = P["tw"] / P["th"]
        if sw / sh > ta:
            bh, bw = sh, sh * ta
        else:
            bw, bh = sw, sw / ta
        u = min(1.0, max(0.0, t / P["clip_len"]))
        e = u * u * (3 - 2 * u)
        cam = P["cam"]
        z0 = z1 = 1.0
        fx = fy = 0.5
        if cam == "zoom_in":
            z0, z1 = 1.0, 1.18
        elif cam == "zoom_out":
            z0, z1 = 1.18, 1.0
        elif cam == "pan_left":
            z0 = z1 = 1.17
            fx = 0.92 - 0.84 * e
        elif cam == "pan_right":
            z0 = z1 = 1.17
            fx = 0.08 + 0.84 * e
        elif cam == "pan_up":
            z0 = z1 = 1.17
            fy = 0.92 - 0.84 * e
        elif cam == "pan_down":
            z0 = z1 = 1.17
            fy = 0.08 + 0.84 * e
        else:
            z0, z1 = 1.0, 1.16
            fx, fy = 0.2 + 0.6 * e, 0.3 + 0.35 * e
        z = z0 + (z1 - z0) * e
        ww, wh = bw / z, bh / z
        x0, y0 = (sw - ww) * fx, (sh - wh) * fy
        if P["shake"]:
            x0 += ww * 0.012 * (math.sin(t * 19) + .6 * math.sin(t * 31))
            y0 += wh * 0.012 * (math.cos(t * 23) + .6 * math.sin(t * 37))
        x0 = min(max(0, x0), sw - ww)
        y0 = min(max(0, y0), sh - wh)
        return (x0, y0, x0 + ww, y0 + wh)

    def draw_fx(self, fr, P, t, names):
        W, H, k = self.W, self.H, self.k
        d = ImageDraw.Draw(fr, "RGBA")
        for name in names:
            if name == "fog":
                off = int((t * 0.035 % 1.0) * W)
                fr.paste(self.fogc, (0, 0), self.fog.crop((off, 0, off + W, H)))
                continue
            if name == "rays":
                lv = int(2.5 + 2.4 * math.sin(t * 0.9 + P["si"]))
                off = int((0.5 + 0.5 * math.sin(t * 0.35)) * (self.rays[0].width - W))
                fr.paste(self.rayc, (0, 0), self.rays[max(0, min(5, lv))].crop((off, 0, off + W, H)))
                continue
            if name == "ripple":
                for i in range(3):
                    u = (t * 0.45 + i / 3.0) % 1
                    rx = u * W * 0.4
                    ry = rx * 0.26
                    cx_, cy_ = W * 0.5, H * 0.9
                    d.ellipse((cx_ - rx, cy_ - ry, cx_ + rx, cy_ + ry), outline=(255, 255, 255, int((1 - u) * 150)),
                              width=max(2, int(3 * k)))
                continue
            for p in P["fxd"].get(name, []):
                ph = p["ph"]
                if name == "rain":
                    x = (p["x"] - t * 0.05) % 1
                    y = (p["y"] + p["sp"] * t * 6.5) % 1
                    ln = p["sz"] * 30 * k
                    d.line((x * W, y * H, x * W - ln * .22, y * H + ln), fill=(205, 225, 255, int(p["a"] * .75)),
                           width=max(1, int(1.8 * k)))
                elif name == "snow":
                    y = (p["y"] + p["sp"] * t * 1.7) % 1
                    x = p["x"] + .03 * math.sin(ph + t * .9)
                    r = p["sz"] * 3.2 * k
                    d.ellipse((x * W - r, y * H - r, x * W + r, y * H + r), fill=(255, 255, 255, p["a"]))
                elif name == "dust":
                    y = (p["y"] - p["sp"] * t * .8) % 1
                    x = p["x"] + .02 * math.sin(ph + t * .8)
                    r = p["sz"] * 2.6 * k
                    a = int(p["a"] * (.6 + .4 * math.sin(ph + t * 1.7)) * .8)
                    d.ellipse((x * W - r, y * H - r, x * W + r, y * H + r), fill=(255, 245, 225, a))
                elif name == "bubbles":
                    y = (p["y"] - p["sp"] * t * 1.3) % 1
                    x = p["x"] + .025 * math.sin(ph + t)
                    r = p["sz"] * 8 * k
                    d.ellipse((x * W - r, y * H - r, x * W + r, y * H + r), outline=(255, 255, 255, int(p["a"] * .8)),
                              width=max(2, int(2.4 * k)))
                elif name == "fireflies":
                    x = p["x"] + .05 * math.sin(ph + t * .5) + .03 * math.sin(ph * 2 + t * .9)
                    y = p["y"] + .05 * math.cos(ph + t * .6)
                    pulse = max(0.0, math.sin(ph * 3 + t * 2.1)) ** 2
                    sz = int(p["sz"] * 34 * k)
                    sp_ = glow_sprite((255, 238, 140), sz, round(0.25 + 0.75 * pulse, 1))
                    fr.paste(sp_, (int(x * W - sz / 2), int(y * H - sz / 2)), sp_)
                elif name == "embers":
                    y = (p["y"] - p["sp"] * t * 2.2) % 1
                    x = p["x"] + .04 * math.sin(ph + t * 2)
                    sz = int(p["sz"] * 24 * k)
                    sp_ = glow_sprite((255, 150, 60), sz, round(0.35 + 0.65 * y, 1))
                    fr.paste(sp_, (int(x * W - sz / 2), int(y * H - sz / 2)), sp_)
                elif name == "sparkles":
                    x, y = p["x"] * W, p["y"] * H
                    tw_ = max(0.0, math.sin(ph + t * 2.4)) ** 2
                    s = p["sz"] * 13 * k * (.25 + .75 * tw_)
                    q = s * .22
                    d.polygon([(x, y - s), (x + q, y - q), (x + s, y), (x + q, y + q), (x, y + s), (x - q, y + q),
                               (x - s, y), (x - q, y - q)], fill=(255, 255, 255, int(120 + 135 * tw_)))
                elif name == "stars":
                    x, y = p["x"] * W, p["y"] * H
                    s = p["sz"] * 4.6 * k * (.45 + .55 * abs(math.sin(ph + t * 1.5)))
                    q = s * .25
                    d.polygon([(x, y - s), (x + q, y - q), (x + s, y), (x + q, y + q), (x, y + s), (x - q, y + q),
                               (x - s, y), (x - q, y - q)], fill=(255, 255, 255, p["a"] + 40))
                elif name == "confetti":
                    y = (p["y"] + p["sp"] * t * 2.4) % 1
                    x = p["x"] + .05 * math.sin(ph + t * 3)
                    a_ = ph + t * 6
                    w_, h_ = p["sz"] * 9 * k, p["sz"] * 4.5 * k * abs(math.cos(a_ * .7)) + 1
                    ca, sa = math.cos(a_), math.sin(a_)
                    pts = [(x * W + ca * dx - sa * dy, y * H + sa * dx + ca * dy)
                           for dx, dy in ((-w_, -h_), (w_, -h_), (w_, h_), (-w_, h_))]
                    d.polygon(pts, fill=CONF_COL[p["c"] % 6] + (235,))
                elif name == "hearts":
                    y = (p["y"] - p["sp"] * t * 1.7) % 1
                    x = p["x"] + .045 * math.sin(ph + t * 1.3)
                    s = p["sz"] * 17 * k
                    d.polygon([(x * W + hx * s, y * H + hy * s) for hx, hy in HEART_PTS],
                              fill=(255, 112, 168, int(p["a"] * .9)))
                elif name == "leaves":
                    y = (p["y"] + p["sp"] * t * 1.5) % 1
                    x = p["x"] + .07 * math.sin(ph + t * 1.1)
                    a_ = ph + t * 2.2
                    rw, rh = p["sz"] * 9 * k, p["sz"] * 4.2 * k
                    ca, sa = math.cos(a_), math.sin(a_)
                    pts = [(x * W + ca * math.cos(q) * rw - sa * math.sin(q) * rh,
                            y * H + sa * math.cos(q) * rw + ca * math.sin(q) * rh)
                           for q in [i * math.pi / 5 for i in range(10)]]
                    d.polygon(pts, fill=LEAF_COL[p["c"] % 4] + (225,))
                elif name == "speedlines":
                    r0 = W * (0.34 + 0.16 * p["x"])
                    ln = W * (0.12 + 0.22 * p["y"])
                    fl = 0.5 + 0.5 * math.sin(t * 15 + ph * 3)
                    cx_, cy_ = W / 2, H * 0.45
                    ca, sa = math.cos(ph), math.sin(ph)
                    d.line((cx_ + ca * r0, cy_ + sa * r0, cx_ + ca * (r0 + ln), cy_ + sa * (r0 + ln)),
                           fill=(255, 255, 255, int(p["a"] * fl)), width=max(2, int(3 * k)))

    def frame(self, P, t):
        W, H, k = self.W, self.H, self.k
        lead, tail, dd = P["lead"], P["tail"], P["d"]
        tl = t - lead
        if P["mode"] == "full":
            fr = P["src"].resize((W, H), Image.BICUBIC, box=self.window(P, t))
        else:
            bw_, bh_ = P["bg"].size
            ox = (bw_ - W) * (0.5 + 0.5 * math.sin(t * 0.35 + P["si"]))
            oy = (bh_ - H) * (0.5 + 0.5 * math.cos(t * 0.27 + P["si"] * 1.7))
            fr = P["bg"].crop((int(ox), int(oy), int(ox) + W, int(oy) + H))
            for i, (col, sx, sy, sp_) in enumerate(((self.accent, .15, .25, .3), (self.c2, .8, .6, .22),
                                                    (self.accent, .5, .85, .17))):
                size = int(W * 0.8)
                gs = glow_sprite(col, size, 0.38)
                px_ = W * (sx + .1 * math.sin(t * sp_ + i * 2)) - size / 2
                py_ = H * (sy + .06 * math.cos(t * sp_ * 1.3 + i)) - size / 2
                fr.paste(gs, (int(px_), int(py_)), gs)
            if P["amb"]:
                self.draw_fx(fr, P, t, [P["amb"]])
            bob = int(math.sin(t * 1.3) * 3 * k)
            fr.paste(self.shadow, (self.cx - 60, self.cy - 60 + bob), self.shadow)
            fr.paste(self.border, (self.cx - self.bw, self.cy - self.bw + bob), self.border)
            card = P["src"].resize((self.cw, self.ch), Image.BICUBIC, box=self.window(P, t))
            sh_off = int(((t * 0.32) % 2.2 - 0.6) * self.cw)
            if -self.cw < sh_off < self.cw * 2:
                bx = max(0, min(self.band.width - self.cw, self.cw + sh_off - int(self.cw * 0.5)))
                shine = self.band.crop((bx, 0, bx + self.cw, self.ch))
                card.paste(self.white.crop((0, 0, self.cw, self.ch)), (0, 0), shine)
            fr.paste(card, (self.cx, self.cy + bob), self.cmask)
        fr.paste(self.black, (0, 0), self.shade)
        names = list(P["fxs"])
        if P["mode"] == "full" and P["amb"]:
            names.insert(0, P["amb"])
        self.draw_fx(fr, P, t, names)
        fr.paste(self.grainc, (0, 0), self.grain[int(t * self.fps) % 4])
        for ft in P["flash"]:
            dt = t - ft
            if 0 < dt < 0.4:
                a = (1 - dt / 0.4) ** 2 * (0.8 if dt < 0.09 else 0.35 + 0.35 * abs(math.sin(dt * 40)))
                fr = Image.blend(fr, self.white, min(0.85, a))
        if P["badge"] is not None and lead + 0.9 < t < dd - tail - 0.2:
            sc_ = ease_back((t - 0.9 - lead) / 0.5)
            b = P["badge"]
            if sc_ > 0.03:
                bb = b if abs(sc_ - 1) < 0.02 else b.resize((max(2, int(b.width * sc_)), max(2, int(b.height * sc_))),
                                                             Image.BICUBIC)
                if P["mode"] == "frame":
                    bx_, by_ = self.cx + self.cw - b.width * 0.72, self.cy - b.height * 0.32
                else:
                    bx_, by_ = W - b.width - W * 0.035, H * 0.085
                fade = min(1, (dd - tail - 0.2 - t) / 0.3)
                put(fr, bb, bx_ + (b.width - bb.width) / 2, by_ + (b.height - bb.height) / 2, fade)
        tin, tout = P.get("tr_in", 0.0), P.get("tr_out", 0.0)
        if P["head"] and not (tail and t > dd - tail):
            fo = min(1.0, max(0.0, (dd - 0.04 - t) / 0.2)) if tout else 1.0  # hilang sebelum transisi
            for spr, x, y, i in P["head"]:
                u = (tl - (0.15 + i * 0.11) - tin) / 0.32
                if u > 0:
                    put(fr, spr, x, y + (1 - ease_back(u)) * 20 * k, min(1, u * 1.6) * fo)
            hy, hw = P["head_ul"]
            ul = ease_out((tl - (0.25 + len(P["head"]) * 0.11) - tin) / 0.5)
            if ul > 0.01 and fo > 0.01:
                wd = max(hw * 0.5, W * 0.12) * ul
                hx = P["head_x"]
                ImageDraw.Draw(fr, "RGBA").rounded_rectangle((hx, hy + 4 * k, hx + wd, hy + 9 * k), int(3 * k),
                                                             fill=self.accent + (int(255 * fo),))
        for ci, c in enumerate(P["caps"]):
            ts = max(c["t0"] - 0.02, tin)  # caption baru muncul setelah transisi selesai
            if ts <= t < c["t1"]:
                act = 0
                for n, (a0, a1) in enumerate(c["wt"]):
                    if t >= a0:
                        act = n
                sp = self.caption_sprite(P, ci, act)
                u = (t - ts) / 0.18
                yc = 0.70 if P["mode"] == "full" else 0.815
                fo = min(1.0, max(0.0, (dd - 0.02 - t) / 0.12)) if tout else 1.0
                yb = H * yc + self.cap_h1 / 2  # sisi bawah kotak tetap; kotak 2 baris tumbuh ke atas
                put(fr, sp, (W - sp.width) / 2, yb - sp.height + (1 - ease_out(u)) * 20 * k,
                    min(1, u * 1.5 + .1) * fo)
                break
        if lead and t < lead:
            a = 0.93 if t < lead - 0.7 else 0.93 * max(0.0, 1 - (t - (lead - 0.7)) / 0.7)
            fr = Image.blend(fr, self.introbg, a)
            fa = a / 0.93
            for spr, x, y, i in P["intro"]:
                u = (t - (0.15 + i * 0.14)) / 0.42
                if u > 0:
                    put(fr, spr, x, y + (1 - ease_back(u)) * 50 * k, min(1, u * 1.5) * fa)
            iy, iw = P["intro_ul"]
            ul = ease_out((t - 0.5) / 0.6)
            if ul > .01:
                wd = max(iw * 0.55, W * 0.2) * ul
                ImageDraw.Draw(fr, "RGBA").rounded_rectangle((W / 2 - wd, iy + 10 * k, W / 2 + wd, iy + 18 * k),
                                                             int(4 * k), fill=self.accent + (int(255 * fa),))
            pu = ease_out((t - 0.8) / 0.4)
            pl = P["intro_pill"]
            put(fr, pl, (W - pl.width) / 2, iy + 40 * k + (1 - pu) * 20 * k, pu * fa)
        if tail and t > dd - tail:
            u = t - (dd - tail)
            fr = Image.blend(fr, self.introbg, 0.9 * min(1.0, u / 0.5))
            for spr, x, y, i in P["outro"]:
                uu = (u - (0.2 + i * 0.15)) / 0.45
                if uu > 0:
                    put(fr, spr, x, y + (1 - ease_back(uu)) * 50 * k, min(1, uu * 1.5))
            oy, ow = P["outro_ul"]
            ul = ease_out((u - 0.6) / 0.6)
            if ul > .01:
                wd = max(ow * 0.5, W * 0.18) * ul
                ImageDraw.Draw(fr, "RGBA").rounded_rectangle((W / 2 - wd, oy + 10 * k, W / 2 + wd, oy + 18 * k),
                                                             int(4 * k), fill=self.accent + (255,))
            if P["outro_pill"] is not None:
                pu = ease_out((u - 1.0) / 0.4)
                pl = P["outro_pill"]
                put(fr, pl, (W - pl.width) / 2, oy + 44 * k + (1 - pu) * 20 * k, pu)
        d = ImageDraw.Draw(fr, "RGBA")
        n, si = self.n, P["si"]
        m, gap, hh = int(W * 0.045), int(6 * k), max(4, int(6 * k))
        segw = (W - 2 * m - gap * (n - 1)) / n
        y0 = int(H * 0.016)
        for j in range(n):
            xa = m + j * (segw + gap)
            d.rounded_rectangle((xa, y0, xa + segw, y0 + hh), hh // 2, fill=(255, 255, 255, 80))
            f = 1.0 if j < si else (min(1.0, t / dd) if j == si else 0.0)
            if f > 0.01:
                d.rounded_rectangle((xa, y0, xa + max(hh, segw * f), y0 + hh), hh // 2, fill=(255, 255, 255, 240))
        if self.brand:
            if "brand" not in P["spr"]:
                P["spr"]["brand"] = text_sprite(self.brand, self.f_chip, (255, 255, 255, 215), stroke=2, tight=True)
            b = P["spr"]["brand"]
            put(fr, b, W - b.width - int(W * 0.045), int(H * 0.034), 0.9)
        return fr


# ----------------------------------------------------------------------------
# Job di latar belakang
# ----------------------------------------------------------------------------
JOBS = {}


def job_get(pid, kind):
    return JOBS.get((pid, kind)) or {"state": "idle", "progress": 0, "message": "", "errors": {}, "done": 0}


def images_job(pid, ids, force):
    key = (pid, "img")
    job = JOBS[key] = {"state": "running", "progress": 0, "message": "Menyiapkan…", "errors": {}, "done": 0}
    try:
        S = load_settings()
        gem = S.get("image_provider") == "gemini"
        P = load_project(pid)
        todo = [s["id"] for s in P["plan"]["scenes"]
                if (ids == "all" or s["id"] in ids) and (force or not s.get("image"))]
        lk, stop, fin = threading.Lock(), {"v": False}, {"n": 0}
        (pdir(pid) / "img").mkdir(exist_ok=True)

        def get_refs(sid):
            """Gambar acuan: referensi buatan pengguna, atau gambar adegan lain yang sudah jadi (jangkar gaya & tokoh)."""
            P2 = load_project(pid)
            ref = P2.get("ref_image")
            if ref and (pdir(pid) / "img" / ref).exists():
                return [pdir(pid) / "img" / ref]
            for s in P2["plan"]["scenes"]:
                if s["id"] != sid and s.get("image") and (pdir(pid) / "img" / s["image"]).exists():
                    return [pdir(pid) / "img" / s["image"]]
            return []

        def work(sid):
            if stop["v"]:
                return
            try:
                P2 = load_project(pid)
                sc = next((s for s in P2["plan"]["scenes"] if s["id"] == sid), None)
                if not sc:
                    return
                refs = [Image.open(p).convert("RGB") for p in get_refs(sid)] if gem else None
                seed = P2.get("seed", 1) + sid * 7 + (random.randint(1, 9999) if force else 0)
                img = generate_image(S, final_prompt(P2["plan"], sc), seed, refs)
                name = f"s{sid}_{int(time.time() * 1000) % 10 ** 9}.jpg"
                img.save(pdir(pid) / "img" / name, quality=93)
                with LOCK:
                    P3 = load_project(pid)
                    for s in P3["plan"]["scenes"]:
                        if s["id"] == sid:
                            s["image"] = name
                    save_project(P3)
                with lk:
                    job["done"] += 1
            except Exception as e:
                with lk:
                    job["errors"][str(sid)] = str(e)
                if any(w in str(e) for w in ("Token", "Account ID", "401", "403", "API key")):
                    stop["v"] = True
            finally:
                with lk:
                    fin["n"] += 1
                    job["progress"] = int(100 * fin["n"] / max(1, len(todo)))
                    job["message"] = f"Membuat gambar… {fin['n']}/{len(todo)}"

        rest = list(todo)
        if gem and rest and not get_refs(rest[0]):  # belum ada jangkar: buat satu dulu, lainnya meniru gayanya
            job["message"] = "Membuat gambar acuan gaya & tokoh…"
            work(rest.pop(0))
        with ThreadPoolExecutor(max_workers=2 if gem else 3) as ex:
            list(ex.map(work, rest))
        job["progress"] = 100
        job["state"] = "done"
        job["message"] = "Selesai" if not job["errors"] else f"Selesai dengan {len(job['errors'])} error"
    except Exception as e:
        job["state"] = "error"
        job["message"] = str(e)


def placeholder_image(plan, sc, theme):
    im = Image.new("RGB", (1024, 1024))
    c1, c2 = hex2rgb(theme["bg1"]), hex2rgb(theme["bg2"])
    d = ImageDraw.Draw(im)
    for y in range(1024):
        t = y / 1023
        d.line([(0, y), (1024, y)], fill=tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3)))
    d.text((512, 512), f"Adegan {sc['id']}", font=get_font(70), fill=(255, 255, 255), anchor="mm")
    return im


def run_ff(cmd, what):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode != 0:
        raise RuntimeError(f"FFmpeg gagal ({what}): {r.stderr.strip()[-700:]}")


def render_job(pid):
    key = (pid, "render")
    job = JOBS[key] = {"state": "running", "progress": 0, "message": "Menyiapkan…", "errors": {}, "done": 0}
    try:
        if not shutil.which("ffmpeg"):
            raise RuntimeError("ffmpeg belum terpasang. Jalankan: pkg install ffmpeg")
        S = load_settings()
        P = load_project(pid)
        plan = P["plan"]
        scenes = plan["scenes"]
        n = len(scenes)
        W, H, fps = QUALITY.get(S.get("quality"), QUALITY["normal"])
        theme = THEMES[plan.get("theme", "dongeng")]
        work = pdir(pid) / "work"
        if work.exists():
            shutil.rmtree(work)
        work.mkdir()
        media = pdir(pid) / "media"
        intro_on, outro_on = bool(S.get("intro", True)), bool(S.get("outro", True))

        tim = []
        for i, sc in enumerate(scenes):
            lead = 2.0 if (i == 0 and intro_on) else 0.0
            tail = 2.2 if (i == n - 1 and outro_on) else 0.0
            a = sc.get("audio")
            ap = media / a if a else None
            cut = sc.get("acut")
            if ap and ap.exists():
                ad = media_duration(ap)
                base, src, vo = max(1.5, ad + 0.35), (ap, 0.0, ad + 0.2), ad
            elif cut and P.get("full_audio") and (media / P["full_audio"]).exists():
                base = max(1.5, cut["dur"])
                src, vo = (media / P["full_audio"], cut["start"], base), base - 0.25
            else:
                base = max(1.5, float(sc.get("duration") or 4))
                src, vo = None, base - 0.4
            tim.append({"d": base + lead + tail, "lead": lead, "tail": tail, "src": src, "vo": vo})
        total = sum(t["d"] for t in tim)
        T = [round(min(STYLE["trans_max"], 0.25 * min(tim[i]["d"], tim[i + 1]["d"])), 3) for i in range(n - 1)]
        R = Renderer(theme, W, H, fps, S.get("brand", ""), S.get("layout", "auto"), n,
                     plan.get("title", ""), plan.get("genre", ""),
                     (S.get("outro_title") or "TAMAT", S.get("outro_sub") or ""))

        clips, frames_done = [], 0
        est_frames = int(total * fps) + n * fps
        for i, sc in enumerate(scenes):
            job["message"] = f"Menggambar adegan {i + 1}/{n}…"
            ip = pdir(pid) / "img" / sc["image"] if sc.get("image") else None
            img = Image.open(ip).convert("RGB") if ip and ip.exists() else placeholder_image(plan, sc, theme)
            clip_len = tim[i]["d"] + (T[i] if i < n - 1 else 0)
            Pz = R.prepare(sc, i, tim[i]["d"], clip_len, img, 0.12, tim[i]["vo"], tim[i]["lead"], tim[i]["tail"],
                           T[i - 1] if i > 0 else 0.0, T[i] if i < n - 1 else 0.0)
            out = work / f"clip{i}.mp4"
            cmd = ["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24",
                   "-s", f"{W}x{H}", "-framerate", str(fps), "-i", "-", "-c:v", "libx264", "-preset", "ultrafast",
                   "-crf", "17", "-pix_fmt", "yuv420p", "-r", str(fps), str(out)]
            logf = open(work / f"clip{i}.log", "wb")
            pr = subprocess.Popen(cmd, stdin=subprocess.PIPE, stderr=logf)
            try:
                for fi in range(int(round(clip_len * fps))):
                    pr.stdin.write(R.frame(Pz, fi / fps).tobytes())
                    frames_done += 1
                    if fi % 10 == 0:
                        job["progress"] = min(88, int(88 * frames_done / est_frames))
                pr.stdin.close()
            except BrokenPipeError:
                pass
            pr.wait()
            logf.close()
            if pr.returncode != 0:
                raise RuntimeError("FFmpeg gagal di adegan %d: %s" % (
                    i + 1, (work / f"clip{i}.log").read_text(errors="ignore")[-600:]))
            clips.append(out)

        job["message"] = "Menyiapkan audio…"
        lst = []
        for i, t in enumerate(tim):
            wav = work / f"a{i}.wav"
            if t["src"]:
                p_, st, take = t["src"]
                af = "aresample=44100" + (f",adelay={int(t['lead'] * 1000)}:all=1" if t["lead"] else "") + \
                     f",apad=whole_dur={t['d']:.3f}"
                run_ff(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-ss", f"{st:.3f}", "-t",
                        f"{take:.3f}", "-i", str(p_), "-af", af, "-ar", "44100", "-ac", "2",
                        "-t", f"{t['d']:.3f}", str(wav)], f"audio {i + 1}")
            else:
                run_ff(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i",
                        "anullsrc=r=44100:cl=stereo", "-t", f"{t['d']:.3f}", str(wav)], f"hening {i + 1}")
            lst.append(f"file '{wav.as_posix()}'")
        (work / "audio.txt").write_text("\n".join(lst), "utf-8")

        job["message"] = "Menggabungkan klip & transisi…"
        job["progress"] = 90
        cmd = ["ffmpeg", "-y", "-hide_banner", "-loglevel", "error"]
        for c in clips:
            cmd += ["-i", str(c)]
        cmd += ["-f", "concat", "-safe", "0", "-i", str(work / "audio.txt")]
        bgm = media / P["bgm"] if P.get("bgm") and (media / P["bgm"]).exists() else None
        if bgm:
            cmd += ["-stream_loop", "-1", "-i", str(bgm)]
        fc = [f"[{i}:v]fps={fps},format=yuv420p[v{i}]" for i in range(n)]
        cur, S_acc = "[v0]", 0.0
        for k in range(1, n):
            S_acc += tim[k - 1]["d"]
            tr = scenes[k - 1].get("transition", "fade")
            if tr not in TRANSITIONS:
                tr = "fade"
            if STYLE["soft_transitions"] and tr not in SOFT_TR:
                tr = SOFT_MAP.get(tr, "fade")
            fc.append(f"{cur}[v{k}]xfade=transition={tr}:duration={T[k - 1]:.3f}:offset={S_acc:.3f}[x{k}]")
            cur = f"[x{k}]"
        fc.append(f"{cur}format=yuv420p[v]")
        fade_st = max(0, total - 1.0)
        if bgm:
            vol = float(S.get("music_volume", 0.14))
            fc.append(f"[{n}:a]aresample=44100[va]")
            fc.append(f"[{n + 1}:a]aresample=44100,volume={vol},afade=t=in:d=1.5[bg]")
            fc.append(f"[va][bg]amix=inputs=2:duration=first:dropout_transition=0:normalize=0,"
                      f"afade=t=out:st={fade_st:.2f}:d=1.0[a]")
        else:
            fc.append(f"[{n}:a]aresample=44100,afade=t=out:st={fade_st:.2f}:d=0.8[a]")
        outp = pdir(pid) / "out.mp4"
        cmd += ["-filter_complex", ";".join(fc), "-map", "[v]", "-map", "[a]", "-t", f"{total:.3f}",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "21", "-pix_fmt", "yuv420p", "-r", str(fps),
                "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart", str(outp)]
        run_ff(cmd, "gabung")
        shutil.rmtree(work, ignore_errors=True)
        job.update(state="done", progress=100, message=f"Selesai · {total:.0f} detik · {W}x{H}")
    except Exception as e:
        traceback.print_exc()
        job.update(state="error", message=str(e))


# ----------------------------------------------------------------------------
# Antarmuka web
# ----------------------------------------------------------------------------
HTML = r'''<!doctype html>
<html lang="id"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="theme-color" content="#14183A">
<title>Studio Cerita</title>
<style>
:root{--ink:#14183A;--ink2:#1E2457;--mut:#667091;--bg:#F3F4FA;--card:#fff;--pri:#4F46E5;--pri2:#6D5EF5;--gold:#F5B83D;--line:#E4E6F3;--ok:#16A34A;--bad:#DC2626;
--sh:0 1px 2px rgba(20,24,58,.05),0 8px 24px -12px rgba(20,24,58,.18);--r:18px}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.5 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;padding-bottom:104px;-webkit-font-smoothing:antialiased}
header{position:sticky;top:0;z-index:10;background:linear-gradient(135deg,var(--ink),var(--ink2));color:#fff;display:flex;align-items:center;justify-content:space-between;gap:10px;padding:12px 16px;box-shadow:0 4px 20px -8px rgba(0,0,0,.5)}
.logo{display:flex;align-items:center;gap:10px;font-size:18px;font-weight:800}
.logo i{width:32px;height:32px;border-radius:10px;background:linear-gradient(135deg,var(--gold),#FF8A5B);display:grid;place-items:center;font-style:normal;font-size:16px}
.logo span{color:var(--gold)}
.hbtns{display:flex;gap:8px;flex:0 0 auto}
.hbtns button{background:#ffffff14;border:1px solid #ffffff2a;color:#fff;border-radius:12px;height:38px;min-width:38px;padding:0 14px;font:600 14px inherit;white-space:nowrap}
#steps{position:sticky;top:62px;z-index:9;display:flex;gap:6px;padding:10px 12px;overflow-x:auto;background:#ffffffee;backdrop-filter:blur(10px);-webkit-backdrop-filter:blur(10px);border-bottom:1px solid var(--line);scrollbar-width:none}
#steps::-webkit-scrollbar{display:none}
#steps button{flex:1;min-width:92px;border:0;background:#EDEFFA;color:var(--mut);padding:9px 8px;border-radius:12px;font:700 13px inherit;white-space:nowrap}
#steps button.on{background:linear-gradient(135deg,var(--pri),var(--pri2));color:#fff;box-shadow:0 6px 14px -6px #4F46E5aa}
#steps button.done{color:var(--ok)}
main{padding:16px 14px;max-width:760px;margin:auto}
.card{background:var(--card);border:1px solid var(--line);border-radius:var(--r);padding:18px 16px;margin-bottom:14px;box-shadow:var(--sh);animation:up .35s ease both}
@keyframes up{from{opacity:0;transform:translateY(8px)}to{opacity:1;transform:none}}
h2{margin:2px 0 12px;font-size:21px}h3{margin:0 0 8px;font-size:16px}
.hero{background:linear-gradient(135deg,var(--ink),#2B3580);color:#fff;border:0}.hero .mut{color:#C7CDF3}
label{display:block;font-weight:700;font-size:13px;margin:14px 0 6px}
input,select,textarea{width:100%;padding:12px 14px;border:1.5px solid var(--line);border-radius:12px;font:inherit;font-size:16px;background:#FAFAFE;color:var(--ink);-webkit-appearance:none;appearance:none}
select{background-image:url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='12' height='8' fill='none' stroke='%23667091' stroke-width='2'%3E%3Cpath d='M1 1l5 5 5-5'/%3E%3C/svg%3E");background-repeat:no-repeat;background-position:right 14px center;padding-right:36px}
input:focus,select:focus,textarea:focus{outline:0;border-color:var(--pri);background:#fff;box-shadow:0 0 0 4px #4F46E51f}
textarea{min-height:84px;resize:vertical}
.btn{display:inline-flex;align-items:center;justify-content:center;gap:6px;border:0;background:linear-gradient(135deg,var(--pri),var(--pri2));color:#fff;font-weight:700;padding:13px 18px;border-radius:14px;font-size:15px;box-shadow:0 8px 18px -10px #4F46E5;cursor:pointer}
.btn:active{transform:scale(.97)}.btn:disabled{opacity:.55}
.btn.sec{background:#EAEDFA;color:var(--ink);box-shadow:none}.btn.gold{background:linear-gradient(135deg,#FFC94D,var(--gold));color:#2b2100;box-shadow:0 8px 18px -10px #F5B83D}.btn.bad{background:#FDECEC;color:var(--bad);box-shadow:none}
.btn.sm{padding:8px 12px;font-size:13px;border-radius:10px}
.row{display:flex;gap:10px;flex-wrap:wrap}.row>*{flex:1;min-width:120px}
.rowh{display:flex;align-items:center;justify-content:space-between;gap:8px}
.bar{position:fixed;left:0;right:0;bottom:0;z-index:8;background:#ffffffee;backdrop-filter:blur(12px);-webkit-backdrop-filter:blur(12px);border-top:1px solid var(--line);padding:12px 14px calc(12px + env(safe-area-inset-bottom));display:flex;gap:10px}
.bar .btn{flex:1;padding:14px}
.mut{color:var(--mut);font-size:13.5px}.hint{font-size:12.5px;color:var(--mut);margin:6px 0 0}
.pre{white-space:pre-wrap;background:#F3F4FC;border:1px solid #E9EBF8;border-radius:12px;padding:12px;font-size:14px;margin:6px 0 8px}
.tag{display:inline-block;background:#EDEFFA;border-radius:999px;padding:2px 10px;font-size:12px;color:var(--mut);font-weight:700}
.prog{height:12px;background:#E6E8F6;border-radius:99px;overflow:hidden;margin:14px 0}.prog i{display:block;height:100%;background:linear-gradient(90deg,var(--pri),var(--gold));width:0;transition:width .4s;border-radius:99px}
.stat{display:flex;gap:10px;margin-bottom:6px}.stat div{flex:1;background:#F3F4FC;border-radius:14px;padding:12px;text-align:center}.stat b{display:block;font-size:22px}.stat span{font-size:12px;color:var(--mut);font-weight:600}
.errbox{margin-top:10px;background:#FEF2F2;border:1px solid #FECACA;color:#991B1B;border-radius:12px;padding:12px;font-size:13.5px;word-break:break-word}
#busy{position:fixed;inset:0;background:#0b0e24aa;backdrop-filter:blur(3px);display:none;align-items:center;justify-content:center;z-index:40;color:#fff;font-weight:600;flex-direction:column;gap:14px;text-align:center;padding:20px}
.spin{width:38px;height:38px;border:4px solid #ffffff44;border-top-color:#fff;border-radius:50%;animation:s .9s linear infinite}@keyframes s{to{transform:rotate(360deg)}}
#toast{position:fixed;left:14px;right:14px;top:calc(12px + env(safe-area-inset-top));max-width:520px;margin:auto;background:var(--ink);color:#fff;padding:13px 16px;border-radius:14px;opacity:0;transform:translateY(-14px);transition:.25s;z-index:50;pointer-events:none;box-shadow:0 12px 30px -10px #000a;font-size:14px;word-break:break-word}
#toast.show{opacity:1;transform:none}#toast.err{background:var(--bad)}
video{width:100%;max-height:72vh;border-radius:14px;background:#000}
audio{width:100%;margin-top:8px;height:38px}
.sc{border-left:5px solid var(--gold)}
.idea{border:1.5px solid var(--line);border-radius:14px;padding:12px;margin-top:10px;background:#FBFBFF}
.idea b{font-size:15px}.idea p{margin:4px 0 8px;font-size:14px}
.up{display:flex;align-items:center;gap:8px;margin-top:8px;flex-wrap:wrap}.up input{display:none}
.imgrow{display:flex;gap:12px}.ph{width:110px;flex:0 0 110px;aspect-ratio:4/5;border-radius:12px;background:#EDEFFA;display:grid;place-items:center;overflow:hidden;color:var(--mut);font-size:12px;text-align:center}
.ph img{width:100%;height:100%;object-fit:cover}.grow{flex:1;min-width:0}
details{border:1px solid var(--line);border-radius:14px;padding:4px 14px 12px;margin-top:10px;background:#FBFBFF}
details summary{font-weight:700;cursor:pointer;padding:10px 0}
.dur{display:flex;align-items:center;gap:8px;margin-top:8px}.dur span{flex:1;font-size:13.5px}.dur input{width:92px;flex:0 0 92px;padding:8px 10px}
</style></head><body>
<header><div class="logo"><i>📖</i><div>Studio <span>Cerita</span></div></div><div class="hbtns"><button onclick="go('home')">Proyek</button><button onclick="go('settings')" aria-label="Pengaturan">⚙</button></div></header>
<div id="steps"></div><main id="main"></main><div id="busy"><div class="spin"></div><div id="busym">Memproses…</div></div><div id="toast"></div>
<script>
const $=s=>document.querySelector(s);
const esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
let ST={view:'home',proj:null,pid:null,meta:null,set:null,ideas:[],timer:null,opts:{target:45,lang:'Indonesia',style:'auto',tone:'',provider:'',density:'padat'}};
const STEPS=[['new','1 Ide'],['plan','2 Rancangan'],['voice','3 Narasi'],['images','4 Gambar'],['render','5 Render']];
let tt;function toast(m,bad){const t=$('#toast');t.textContent=m;t.className='show'+(bad?' err':'');clearTimeout(tt);tt=setTimeout(()=>t.className='',bad?5200:2400)}
function busy(m){$('#busym').textContent=m||'Memproses…';$('#busy').style.display='flex'}
async function api(url,opt,msg){if(msg!==false)busy(msg);try{const r=await fetch(url,opt);let j={};try{j=await r.json()}catch(e){}
 if(!r.ok)throw new Error(j.error||('HTTP '+r.status));return j}catch(e){toast(e.message,1);throw e}finally{if(msg!==false)$('#busy').style.display='none'}}
const jget=u=>fetch(u).then(r=>r.json());
const post=(u,b,m)=>api(u,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(b||{})},m);
const imgUrl=n=>`/api/projects/${ST.pid}/img/${n}`, medUrl=n=>`/api/projects/${ST.pid}/media/${n}`;
function stopTimer(){if(ST.timer){clearInterval(ST.timer);ST.timer=null}}
async function go(v){stopTimer();const prev=ST.view;
 if(!ST.meta)ST.meta=await jget('/api/meta');
 if(prev==='plan'&&v!=='plan'&&ST.proj&&$('#p_title')){collectPlan();try{ST.proj=await post(`/api/projects/${ST.pid}/plan/save`,{plan:ST.proj.plan},false)}catch(e){return}}
 ST.view=v;render()}
function steps(){const el=$('#steps');const show=['new','plan','voice','images','render'].includes(ST.view);el.style.display=show?'flex':'none';if(!show)return;
 const has=ST.proj&&ST.proj.plan;
 el.innerHTML=STEPS.map(([k,l],i)=>`<button class="${ST.view===k?'on':''}" ${i>0&&!has?'disabled style="opacity:.45"':''} onclick="go('${k}')">${l}</button>`).join('')}
function render(){steps();({home:vHome,settings:vSettings,new:vNew,plan:vPlan,voice:vVoice,images:vImages,render:vRender})[ST.view]();window.scrollTo(0,0)}
function copyText(t){if(navigator.clipboard&&window.isSecureContext||location.hostname==='127.0.0.1'||location.hostname==='localhost'){navigator.clipboard.writeText(t).then(()=>toast('Disalin ✓'),()=>fb())}else fb();
 function fb(){const a=document.createElement('textarea');a.value=t;document.body.appendChild(a);a.select();try{document.execCommand('copy');toast('Disalin ✓')}catch(e){toast('Gagal menyalin',1)}a.remove()}}
const opt=(o,sel)=>Object.entries(o).map(([k,v])=>`<option value="${esc(k)}" ${k===sel?'selected':''}>${esc(v)}</option>`).join('');

/* ---------- Beranda ---------- */
async function vHome(){
 $('#main').innerHTML=`<div class="card hero"><h2>Video story telling, otomatis ✨</h2><p class="mut">Tulis ide → AI merancang naskah &amp; visual → rekam narasi → gambar dibuat konsisten → render MP4 9:16 dengan motion graphic.</p><button class="btn gold" onclick="newProj()">+ Cerita baru</button></div><div id="plist"></div>`;
 const L=await jget('/api/projects');
 $('#plist').innerHTML=L.length?L.map(p=>`<div class="card"><div class="rowh"><div><h3>${esc(p.name)}</h3><div class="mut">${esc(p.created||'')} · ${p.scenes} adegan ${p.has_video?'· 🎬 sudah dirender':''}</div></div></div><div class="up"><button class="btn sm" onclick="openProj('${p.id}')">Buka</button><button class="btn bad sm" onclick="delProj('${p.id}')">Hapus</button></div></div>`).join(''):'<p class="mut" style="text-align:center">Belum ada proyek.</p>'}
function newProj(){ST.proj=null;ST.pid=null;ST.ideas=[];go('new')}
async function openProj(id){ST.proj=await api('/api/projects/'+id);ST.pid=id;ST.opts=Object.assign(ST.opts,ST.proj.opts||{});go(ST.proj.plan?'plan':'new')}
async function delProj(id){if(!confirm('Hapus proyek ini beserta semua file?'))return;await api('/api/projects/'+id,{method:'DELETE'});vHome()}

/* ---------- 1 Ide ---------- */
async function vNew(){
 if(!ST.set)ST.set=await jget('/api/settings');
 const o=ST.opts, idea=ST.proj?ST.proj.idea:(ST.draft||'');
 const prov=Object.fromEntries(Object.entries(ST.set.providers).map(([k,v])=>[k,v.label]));
 $('#main').innerHTML=`<div class="card"><h2>Ide cerita</h2>
 <textarea id="i_idea" rows="4" placeholder="Contoh: Seorang penjaga mercusuar tua yang setiap malam menyalakan lampu untuk kapal yang tak pernah datang…">${esc(idea)}</textarea>
 <div class="up"><button class="btn gold sm" onclick="getIdeas()">✨ Minta rekomendasi cerita</button></div><div id="ideas"></div></div>
 <div class="card"><h3>Pengaturan cerita</h3><div class="row">
 <div><label>Durasi target</label><select id="i_dur">${[30,45,60,90].map(x=>`<option ${x==o.target?'selected':''} value="${x}">${x} detik</option>`).join('')}</select></div>
 <div><label>Bahasa narasi</label><select id="i_lang">${['Indonesia','English'].map(x=>`<option ${x===o.lang?'selected':''}>${x}</option>`).join('')}</select></div></div>
 <label>Kepadatan gambar</label><select id="i_den">${opt({normal:'Normal (±5 dtk / gambar)',padat:'Padat (±3,5 dtk / gambar) — disarankan',sangat:'Sangat padat (±2,6 dtk / gambar)'},o.density||'padat')}</select>
 <p class="hint">Makin padat, makin banyak gambar (butuh lebih banyak kuota Cloudflare).</p>
 <label>Gaya visual (dipakai di semua gambar)</label><select id="i_style"><option value="auto">Biar AI memilih yang cocok</option>${opt(ST.meta.styles,o.style)}</select>
 <label>Nuansa / genre (opsional)</label><input id="i_tone" value="${esc(o.tone)}" placeholder="misal: haru, misteri, lucu, inspiratif">
 <label>Penyedia AI (teks)</label><select id="i_prov">${opt(prov,o.provider||ST.set.provider)}</select></div>
 <div class="bar"><button class="btn" onclick="makePlan()">🧠 Buat rancangan lengkap</button></div>`;
 drawIdeas()}
function readOpts(){ST.opts={target:+$('#i_dur').value,lang:$('#i_lang').value,style:$('#i_style').value,tone:$('#i_tone').value.trim(),provider:$('#i_prov').value,density:$('#i_den').value};ST.draft=$('#i_idea').value;return ST.opts}
async function getIdeas(){const o=readOpts();const j=await post('/api/ideas',{text:ST.draft,lang:o.lang,target:o.target,tone:o.tone,provider:o.provider},'AI sedang mencari ide…');ST.ideas=j.ideas;drawIdeas()}
function drawIdeas(){const el=$('#ideas');if(!el)return;el.innerHTML=ST.ideas.map((x,i)=>`<div class="idea"><b>${esc(x.title)}</b> <span class="tag">${esc(x.genre||'')}</span><p>${esc(x.logline||'')}</p><p class="mut">🎣 ${esc(x.hook||'')}</p><button class="btn sm" onclick="pickIdea(${i})">Pakai ide ini</button></div>`).join('')}
function pickIdea(i){const x=ST.ideas[i];$('#i_idea').value=`${x.title}. ${x.logline||''} Hook: ${x.hook||''}`;window.scrollTo({top:0,behavior:'smooth'});toast('Ide dipilih ✓')}
async function makePlan(){const o=readOpts();const idea=ST.draft.trim();if(!idea)return toast('Tulis ide dulu, atau minta rekomendasi',1);
 ST.proj=await post('/api/projects',{idea,opts:o},false);ST.pid=ST.proj.id;
 ST.proj=await post(`/api/projects/${ST.pid}/plan`,{},'AI sedang merancang cerita (±30-60 detik)…');go('plan')}

/* ---------- 2 Rancangan ---------- */
function vPlan(){const p=ST.proj&&ST.proj.plan;if(!p)return go('new');const M=ST.meta;
 const tot=p.scenes.reduce((a,s)=>a+(+s.duration||0),0), wc=p.scenes.reduce((a,s)=>a+s.narration.split(/\s+/).length,0);
 $('#main').innerHTML=`<div class="card"><h2>Rancangan</h2>
 <label>Judul</label><input id="p_title" value="${esc(p.title)}"><label>Logline</label><textarea id="p_log" rows="2">${esc(p.logline)}</textarea>
 <div class="row"><div><label>Tema motion graphic</label><select id="p_theme">${opt(M.themes,p.theme)}</select></div>
 <div><label>Gaya gambar</label><select id="p_style">${opt(M.styles,p.style.key)}</select></div></div>
 <label>Prompt gaya (dipakai di setiap gambar)</label><textarea id="p_sprompt" rows="3">${esc(p.style.prompt)}</textarea>
 <label>Palet warna (Inggris)</label><input id="p_extra" value="${esc(p.style.extra||'')}">
 <label>Arahan suara narator</label><textarea id="p_narr" rows="2">${esc(p.narrator)}</textarea>
 <p class="hint">${p.scenes.length} adegan · ±${tot.toFixed(0)} detik · ${wc} kata narasi</p></div>
 <div class="card"><h3>Tokoh tetap (agar wajah &amp; pakaian konsisten)</h3><p class="hint">Format per baris: Nama | deskripsi bahasa Inggris</p>
 <textarea id="p_chars" rows="4">${esc(p.characters.map(c=>c.name+' | '+c.look).join('\n'))}</textarea></div>
 ${p.scenes.map((s,i)=>`<div class="card sc" data-i="${i}"><div class="rowh"><h3>Adegan ${i+1} <span class="tag">${esc(s.mood||'')}</span></h3><button class="btn bad sm" onclick="delScene(${i})">Hapus</button></div>
 <label>Judul adegan</label><input data-f="title" value="${esc(s.title)}">
 <label>Narasi</label><textarea data-f="narration" rows="3">${esc(s.narration)}</textarea>
 <label>Teks layar (*kata* = disorot)</label><input data-f="headline" value="${esc(s.headline)}">
 <label>Prompt gambar (Inggris)</label><textarea data-f="image_prompt" rows="3">${esc(s.image_prompt)}</textarea>
 <label>Tokoh di adegan (pisah koma)</label><input data-f="characters" value="${esc((s.characters||[]).join(', '))}">
 <div class="row"><div><label>Efek animasi 1</label><select data-f="fx1">${opt(Object.assign({'':'— tidak ada —'},Object.fromEntries(M.fx.map(c=>[c,c]))),(s.fx||[])[0]||'')}</select></div>
 <div><label>Efek animasi 2</label><select data-f="fx2">${opt(Object.assign({'':'— tidak ada —'},Object.fromEntries(M.fx.map(c=>[c,c]))),(s.fx||[])[1]||'')}</select></div>
 <div><label>Warna suasana</label><select data-f="grade">${opt(Object.fromEntries(M.grades.map(c=>[c,c])),s.grade||'none')}</select></div></div>
 <label>Lencana teks (opsional, maks 3 kata)</label><input data-f="callout" value="${esc(s.callout||'')}" placeholder="misal: 3 hari">
 <div class="row"><div><label>Kamera</label><select data-f="camera">${opt(Object.fromEntries(M.cameras.map(c=>[c,c])),s.camera)}</select></div>
 <div><label>Transisi → berikutnya</label><select data-f="transition">${opt(Object.fromEntries(M.transitions.map(c=>[c,c])),s.transition)}</select></div>
 <div><label>Durasi (dtk)</label><input type="number" step="0.5" min="1.5" data-f="duration" value="${s.duration}"></div></div></div>`).join('')}
 <button class="btn sec" style="width:100%;margin-bottom:14px" onclick="addScene()">+ Tambah adegan</button>
 <div class="card"><h3>Revisi dengan AI</h3><textarea id="p_rev" rows="3" placeholder="Contoh: buat hook lebih mengejutkan, akhiri dengan twist, tambah satu adegan kejar-kejaran…"></textarea>
 <div class="up"><button class="btn gold sm" onclick="reviseAI()">🔁 Revisi</button></div></div>
 <div class="bar"><button class="btn sec" style="flex:0 0 auto" onclick="savePlan()">💾 Simpan</button><button class="btn" onclick="savePlan().then(()=>go('voice'))">Lanjut ke narasi →</button></div>`}
function collectPlan(){const p=ST.proj.plan;p.title=$('#p_title').value;p.logline=$('#p_log').value;p.theme=$('#p_theme').value;
 p.style.key=$('#p_style').value;p.style.prompt=$('#p_sprompt').value;p.style.extra=$('#p_extra').value;p.narrator=$('#p_narr').value;
 p.characters=$('#p_chars').value.split('\n').map(l=>l.split('|')).filter(a=>a.length>1&&a[0].trim()).map(a=>({name:a[0].trim(),look:a.slice(1).join('|').trim()}));
 document.querySelectorAll('.sc[data-i]').forEach(el=>{const s=p.scenes[+el.dataset.i];el.querySelectorAll('[data-f]').forEach(f=>{const k=f.dataset.f;
  if(k==='fx1'||k==='fx2')return;
  s[k]=k==='characters'?f.value.split(',').map(x=>x.trim()).filter(Boolean):(k==='duration'?(+f.value||4):f.value)});
  s.fx=[el.querySelector('[data-f=fx1]').value,el.querySelector('[data-f=fx2]').value].filter(Boolean)})}
async function savePlan(){if($('#p_title'))collectPlan();ST.proj=await post(`/api/projects/${ST.pid}/plan/save`,{plan:ST.proj.plan},'Menyimpan…');toast('Tersimpan ✓')}
function delScene(i){collectPlan();if(ST.proj.plan.scenes.length<=1)return toast('Minimal 1 adegan',1);ST.proj.plan.scenes.splice(i,1);vPlan()}
function addScene(){collectPlan();const sc=ST.proj.plan.scenes;sc.push({id:sc.length+1,title:'Adegan baru',narration:'Tulis narasi di sini.',headline:'',image_prompt:'Describe the scene here',characters:[],camera:'zoom_in',transition:'fade',mood:'',duration:4,fx:[],grade:'none',callout:''});vPlan()}
async function reviseAI(){const t=$('#p_rev').value.trim();if(!t)return toast('Tulis permintaan revisi dulu',1);await savePlan();
 ST.proj=await post(`/api/projects/${ST.pid}/plan`,{instruction:t},'AI merevisi rancangan…');vPlan();toast('Rancangan direvisi ✓')}

/* ---------- 3 Narasi ---------- */
function vVoice(){const p=ST.proj.plan,sc=p.scenes;const full=ST.proj.full_audio;
 const script=sc.map(s=>s.narration).join('\n\n');
 $('#main').innerHTML=`<div class="card"><h2>Naskah narasi</h2><p class="mut">Rekam / buat suaramu dari naskah ini (rekam sendiri atau pakai alat text-to-speech), lalu unggah.</p>
 <label>🎙 Arahan narator</label><div class="pre">${esc(p.narrator||'-')}</div>
 <label>Naskah lengkap</label><div class="pre">${esc(script)}</div>
 <div class="up"><button class="btn sec sm" onclick="copyText(ST.proj.plan.scenes.map(s=>s.narration).join('\\n\\n'))">Salin naskah</button></div></div>
 <div class="card"><h3>Opsi A · Satu file narasi penuh</h3><p class="mut">Unggah satu audio utuh. Aplikasi membagi otomatis ke tiap adegan memakai jeda suara terdekat.</p>
 <div class="up"><label class="btn gold sm">${full?'Ganti file':'Unggah audio penuh'}<input type="file" accept="audio/*,video/*" onchange="upFull(this)"></label>${full?'<button class="btn bad sm" onclick="delFull()">Hapus</button>':''}</div>
 ${full?`<audio controls src="${medUrl(full)}"></audio><p class="hint">Periksa & sesuaikan durasi tiap adegan bila batasnya kurang pas (detik):</p>
 ${sc.map((s,i)=>`<div class="dur"><span>${i+1}. ${esc(s.title)}</span><input type="number" step="0.1" min="1.2" id="cut${i}" value="${s.acut?s.acut.dur:''}"></div>`).join('')}
 <div class="up"><button class="btn sm" onclick="saveCuts()">Simpan durasi</button><span class="hint" id="cutsum"></span></div>`:''}</div>
 <div class="card"><h3>Opsi B · Audio per adegan</h3><p class="mut">Lebih presisi. Audio per adegan menggantikan Opsi A untuk adegan tersebut.</p></div>
 ${sc.map((s,i)=>`<div class="card sc"><h3>${i+1}. ${esc(s.title)} ${s.has_audio?'<span class="tag" style="color:var(--ok)">✓ audio</span>':''}</h3><div class="pre">${esc(s.narration)}</div>
 <div class="up"><button class="btn sec sm" onclick="copyText(ST.proj.plan.scenes[${i}].narration)">Salin</button>
 <label class="btn gold sm">${s.has_audio?'Ganti audio':'Unggah audio'}<input type="file" accept="audio/*,video/*" onchange="upAudio(${s.id},this)"></label>
 ${s.has_audio?`<button class="btn bad sm" onclick="delAudio(${s.id})">Hapus</button>`:''}</div>
 ${s.has_audio?`<audio controls src="${medUrl(s.audio)}"></audio>`:''}</div>`).join('')}
 <div class="bar"><button class="btn" onclick="go('images')">Lanjut ke gambar →</button></div>`;
 if(full)sumCuts();document.querySelectorAll('[id^=cut]').forEach(e=>e.oninput=sumCuts)}
function sumCuts(){let t=0;document.querySelectorAll('[id^=cut]').forEach(e=>t+=+e.value||0);const el=$('#cutsum');if(el)el.textContent='Total '+t.toFixed(1)+' dtk'}
async function uploadTo(url,inp,msg){const f=inp.files[0];if(!f)return;const fd=new FormData();fd.append('file',f);
 ST.proj=await api(url,{method:'POST',body:fd},msg);inp.value=''}
async function upFull(i){await uploadTo(`/api/projects/${ST.pid}/audio/full`,i,'Mengunggah & membagi audio…');vVoice();toast('Audio dibagi per adegan ✓')}
async function saveCuts(){const durs=ST.proj.plan.scenes.map((_,i)=>+$('#cut'+i).value||1.5);ST.proj=await post(`/api/projects/${ST.pid}/audio/cuts`,{durs});toast('Durasi disimpan ✓');vVoice()}
async function delFull(){ST.proj=await post(`/api/projects/${ST.pid}/audio/full/delete`);vVoice()}
async function upAudio(id,i){await uploadTo(`/api/projects/${ST.pid}/scene/${id}/audio`,i,'Mengunggah audio…');vVoice()}
async function delAudio(id){ST.proj=await post(`/api/projects/${ST.pid}/scene/${id}/audio/delete`);vVoice()}

/* ---------- 4 Gambar ---------- */
async function vImages(){if(!ST.set)ST.set=await jget('/api/settings');const sc=ST.proj.plan.scenes;const n=sc.filter(s=>s.image).length;
 $('#main').innerHTML=`<div class="card"><h2>Gambar</h2><div class="stat"><div><b id="im_n">${n}/${sc.length}</b><span>Gambar siap</span></div></div>
 <p class="mut">Dibuat dengan <b id="im_prov">${ST.set&&ST.set.image_provider==='gemini'?'Gemini Nano Banana':'Cloudflare Workers AI'}</b>, gaya <b>${esc(ST.meta.styles[ST.proj.plan.style.key]||'kustom')}</b> dan tokoh tetap yang sama di semua adegan.</p>
 <label>Gambar acuan tokoh / gaya (opsional)</label>
 <div class="up">${ST.proj.ref_image?`<img src="${imgUrl(ST.proj.ref_image)}" style="height:64px;border-radius:10px">`:''}<label class="btn sec sm">${ST.proj.ref_image?'Ganti acuan':'Unggah acuan'}<input type="file" accept="image/*" onchange="upRef(this)"></label>${ST.proj.ref_image?'<button class="btn bad sm" onclick="delRef()">Hapus</button>':''}</div>
 <p class="hint">Dipakai oleh Nano Banana agar semua adegan meniru acuan ini. Tanpa acuan, gambar pertama yang jadi dipakai sebagai acuan adegan lainnya.</p>
 <div class="up"><button class="btn gold" onclick="genImgs(false)">🎨 Buat gambar yang kosong</button><button class="btn sec" onclick="genImgs(true)">Buat ulang semua</button></div>
 <div class="prog"><i id="im_bar"></i></div><div class="mut" id="im_msg"></div><div id="im_err"></div></div>
 ${sc.map(s=>`<div class="card sc"><div class="imgrow"><div class="ph" id="ph${s.id}">${s.image?`<img src="${imgUrl(s.image)}">`:'🖼️<br>belum ada'}</div>
 <div class="grow"><h3>${s.id}. ${esc(s.title)}</h3><div class="mut">${esc(s.headline.replace(/\*/g,''))}</div>
 <div class="up"><button class="btn gold sm" onclick="genOne(${s.id})">🎨 ${s.image?'Buat ulang':'Buat'}</button><label class="btn sec sm">Unggah<input type="file" accept="image/*" onchange="upImg(${s.id},this)"></label></div></div></div>
 <details><summary>Prompt gambar</summary><div class="pre">${esc(s.final_prompt)}</div></details></div>`).join('')}
 <div class="bar"><button class="btn" onclick="go('render')">Lanjut ke render →</button></div>`;
 jget(`/api/projects/${ST.pid}/images/status`).then(j=>{if(j.state==='running')watchImgs()})}
async function genImgs(force){if(force&&!confirm('Semua gambar akan dibuat ulang. Lanjutkan?'))return;await post(`/api/projects/${ST.pid}/images/generate`,{ids:'all',force},false);watchImgs()}
async function genOne(id){await post(`/api/projects/${ST.pid}/images/generate`,{ids:[id],force:true},false);watchImgs()}
function watchImgs(){stopTimer();let last=-1;const tick=async()=>{const j=await jget(`/api/projects/${ST.pid}/images/status`);
 if(!$('#im_bar')){stopTimer();return}
 $('#im_bar').style.width=j.progress+'%';$('#im_msg').textContent=j.message;
 if(j.done!==last){last=j.done;ST.proj=await jget('/api/projects/'+ST.pid);const sc=ST.proj.plan.scenes;$('#im_n').textContent=sc.filter(s=>s.image).length+'/'+sc.length;
  sc.forEach(s=>{const e=$('#ph'+s.id);if(e&&s.image)e.innerHTML=`<img src="${imgUrl(s.image)}">`})}
 const errs=Object.entries(j.errors||{});$('#im_err').innerHTML=errs.map(([k,v])=>`<div class="errbox">Adegan ${k}: ${esc(v)}</div>`).join('');
 if(j.state!=='running'){stopTimer();if(j.state==='done')toast('Selesai ✓',!!errs.length)}};
 tick();ST.timer=setInterval(tick,2000)}
async function upRef(i){await uploadTo(`/api/projects/${ST.pid}/ref`,i,'Mengunggah acuan…');vImages()}
async function delRef(){ST.proj=await post(`/api/projects/${ST.pid}/ref/delete`);vImages()}
async function upImg(id,i){await uploadTo(`/api/projects/${ST.pid}/scene/${id}/image`,i,'Mengunggah gambar…');vImages()}

/* ---------- 5 Render ---------- */
function vRender(){const sc=ST.proj.plan.scenes;const ni=sc.filter(s=>s.image).length,na=sc.filter(s=>s.has_audio||s.acut).length,bg=ST.proj.bgm;
 $('#main').innerHTML=`<div class="card"><h2>Render MP4 9:16</h2><div class="stat"><div><b>${ni}/${sc.length}</b><span>Gambar</span></div><div><b>${na}/${sc.length}</b><span>Narasi</span></div></div>
 <p class="mut">Durasi tiap adegan mengikuti audio narasi. Adegan tanpa gambar memakai latar polos, tanpa audio memakai durasi rancangan. Kualitas &amp; watermark diatur di ⚙ Pengaturan. Biarkan layar tetap menyala.</p>
 <label>🎵 Musik latar (opsional)</label><div class="up"><label class="btn sec sm">${bg?'Ganti musik':'Unggah musik'}<input type="file" accept="audio/*" onchange="upBgm(this)"></label>${bg?'<button class="btn bad sm" onclick="delBgm()">Hapus</button>':''}</div>${bg?`<audio controls src="${medUrl(bg)}"></audio>`:''}
 <button class="btn" id="rbtn" style="width:100%;margin-top:16px" onclick="startRender()">▶ Mulai render</button>
 <div class="prog"><i id="rbar"></i></div><div class="mut" id="rmsg"></div></div><div id="rvid"></div>`;
 jget(`/api/projects/${ST.pid}/render/status`).then(j=>{if(j.state==='running')watchRender();else showVid(j)})}
async function upBgm(i){await uploadTo(`/api/projects/${ST.pid}/bgm`,i,'Mengunggah musik…');vRender()}
async function delBgm(){ST.proj=await post(`/api/projects/${ST.pid}/bgm/delete`);vRender()}
async function startRender(){await post(`/api/projects/${ST.pid}/render`,{},false);$('#rvid').innerHTML='';watchRender()}
function showVid(j){const el=$('#rvid');if(!el)return;if(j.state==='error'){$('#rmsg').innerHTML='<div class="errbox">⚠ '+esc(j.message)+'</div>'}
 if(j.has_video&&j.state!=='running')el.innerHTML=`<div class="card"><h3>Hasil</h3><video controls playsinline src="/api/projects/${ST.pid}/video?t=${Date.now()}"></video><div class="up"><a class="btn gold" href="/api/projects/${ST.pid}/video?dl=1" download>⬇ Unduh MP4</a></div></div>`}
function watchRender(){stopTimer();$('#rbtn').disabled=true;const tick=async()=>{const j=await jget(`/api/projects/${ST.pid}/render/status`);
 if(!$('#rbar')){stopTimer();return}$('#rbar').style.width=j.progress+'%';if(j.state!=='error')$('#rmsg').textContent=j.message;
 if(j.state!=='running'){stopTimer();$('#rbtn').disabled=false;showVid(j)}};tick();ST.timer=setInterval(tick,1500)}

/* ---------- Pengaturan ---------- */
async function vSettings(){ST.set=await jget('/api/settings');const s=ST.set,cf=s.cf;
 const prov=Object.entries(s.providers).map(([k,v])=>`<details><summary>${esc(v.label)}</summary>
 <label>API key</label><input type="password" data-p="${k}" data-f="key" value="${esc(v.key)}" placeholder="isi API key">
 ${'base_url' in v?`<label>Base URL</label><input data-p="${k}" data-f="base_url" value="${esc(v.base_url)}">`:''}
 <label>Model</label><input data-p="${k}" data-f="model" list="dl_${k}" value="${esc(v.model)}"><datalist id="dl_${k}"></datalist>
 <button class="btn sec sm" style="margin-top:8px" onclick="loadModels('${k}',this)">🔄 Cek daftar model</button><div class="hint" id="mh_${k}">Ketuk kolom Model untuk memilih dari daftar.</div></details>`).join('');
 $('#main').innerHTML=`<div class="card"><h2>Pengaturan</h2><label>Penyedia AI teks (perancang cerita)</label><select id="s_prov">${opt(Object.fromEntries(Object.entries(s.providers).map(([k,v])=>[k,v.label])),s.provider)}</select>${prov}</div>
 <div class="card"><h3>🎨 Generator gambar</h3>
 <label>Penyedia gambar</label><select id="img_prov" onchange="provToggle()">${opt({cloudflare:'Cloudflare Workers AI',gemini:'Gemini Nano Banana (pakai API key Gemini)'},s.image_provider||'cloudflare')}</select>
 <div id="box_gem"><label>Model Nano Banana</label><input id="gimg_model" list="gimg_list" value="${esc((s.gimg||{}).model||'')}"><datalist id="gimg_list"></datalist>
 <div class="up"><button class="btn sec sm" onclick="loadImgModels(this)">🔄 Cek model gambar</button></div>
 <p class="hint" id="gimg_hint">Memakai API key Gemini di atas. Tokoh &amp; gaya dijaga konsisten lewat gambar acuan. Model gambar Gemini berbayar per gambar dan sebagian akun butuh billing aktif.</p></div>
 <div id="box_cf"><h3 style="margin-top:14px">Cloudflare Workers AI</h3>
 <label>Account ID</label><input id="cf_acc" value="${esc(cf.account_id)}" placeholder="32 karakter dari dashboard Cloudflare">
 <label>API Token (izin Workers AI)</label><input id="cf_tok" type="password" value="${esc(cf.token)}">
 <label>Model gambar</label><input id="cf_model" list="cf_list" value="${esc(cf.model)}"><datalist id="cf_list">${Object.keys(ST.meta.cf_models).map(k=>`<option value="${k}">`).join('')}</datalist>
 <p class="hint">${Object.entries(ST.meta.cf_models).map(([k,v])=>k.split('/').pop()+': '+v).join(' · ')}</p>
 <label>Langkah (steps)</label><input id="cf_steps" type="number" min="1" max="8" value="${cf.steps||4}"></div>
 <div class="up"><button class="btn sec sm" onclick="testCF()">🧪 Uji generator gambar</button></div></div>
 <div class="card"><h3>🎬 Render</h3><div class="row"><div><label>Kualitas</label><select id="s_q">${opt({ringan:'Ringan 540p',normal:'Normal 720p',tajam:'Tajam 1080p'},s.quality)}</select></div>
 <div><label>Tata letak gambar</label><select id="s_lay">${opt({auto:'Otomatis',full:'Penuh layar',frame:'Bingkai + latar blur'},s.layout)}</select></div></div>
 <label><input type="checkbox" id="s_intro" style="width:auto" ${s.intro!==false?'checked':''}> Kartu judul pembuka animasi (±2 dtk)</label>
 <label><input type="checkbox" id="s_outro" style="width:auto" ${s.outro!==false?'checked':''}> Kartu penutup animasi (±2 dtk)</label>
 <div class="row"><div><label>Judul penutup</label><input id="s_ot" value="${esc(s.outro_title||'TAMAT')}"></div><div><label>Teks bawah penutup</label><input id="s_os" value="${esc(s.outro_sub||'')}"></div></div>
 <label>Watermark / nama channel</label><input id="s_brand" value="${esc(s.brand)}" placeholder="@channelku">
 <label>Volume musik latar: <span id="mv">${s.music_volume}</span></label><input id="s_mv" type="range" min="0.03" max="0.5" step="0.01" value="${s.music_volume}" oninput="$('#mv').textContent=this.value">
 <label>Font kustom (.ttf / .otf, opsional)</label><div class="up"><label class="btn sec sm">Unggah font<input type="file" accept=".ttf,.otf" onchange="upFont(this)"></label></div>
 <p class="hint">${ST.meta.ffmpeg?'✓ ffmpeg terdeteksi':'⚠ ffmpeg belum terpasang (pkg install ffmpeg)'}</p></div>
 <div class="bar"><button class="btn" onclick="saveSettings()">Simpan pengaturan</button></div>`;provToggle()}
function cfBody(){return{account_id:$('#cf_acc').value.trim(),token:$('#cf_tok').value.trim(),model:$('#cf_model').value.trim(),steps:+$('#cf_steps').value||4}}
function provToggle(){const g=$('#img_prov').value==='gemini';$('#box_gem').style.display=g?'block':'none';$('#box_cf').style.display=g?'none':'block'}
function geminiKey(){const e=document.querySelector('[data-p="gemini"][data-f="key"]');return e?e.value.trim():''}
async function testCF(){const j=await post('/api/img/test',{image_provider:$('#img_prov').value,cf:cfBody(),gimg:{model:$('#gimg_model').value.trim()},gemini_key:geminiKey()},'Menguji generator gambar…');toast(`Berhasil ✓ ${j.model.split('/').pop()} · ${j.size} (${j.sec} dtk)`)}
async function loadImgModels(btn){const key=geminiKey();if(!key)return toast('Isi API key Gemini dulu (di bagian Google Gemini)',1);btn.disabled=true;btn.textContent='Memuat…';
 try{const j=await post('/api/models',{provider:'gemini',key,image:true},false);$('#gimg_list').innerHTML=j.models.map(m=>`<option value="${esc(m)}">`).join('');
  $('#gimg_hint').textContent=j.models.length?('Model gambar di akunmu: '+j.models.join(', ')+'. Kosongkan kolom lalu ketuk untuk memilih.'):'Tidak ada model gambar di akun ini.';toast(j.models.length+' model gambar ditemukan ✓')}
 catch(e){}finally{btn.disabled=false;btn.textContent='🔄 Cek model gambar'}}
async function upFont(i){const fd=new FormData();fd.append('file',i.files[0]);await api('/api/settings/font',{method:'POST',body:fd});toast('Font tersimpan ✓')}
async function loadModels(k,btn){const g=f=>document.querySelector(`[data-p="${k}"][data-f="${f}"]`);const key=g('key').value.trim();if(!key)return toast('Isi API key dulu',1);
 btn.disabled=true;btn.textContent='Memuat…';
 try{const j=await post('/api/models',{provider:k,key,base_url:g('base_url')?g('base_url').value:''},false);
  $('#dl_'+k).innerHTML=j.models.map(m=>`<option value="${esc(m)}">`).join('');$('#mh_'+k).textContent=j.models.length+' model ditemukan. Kosongkan kolom Model lalu ketuk untuk memilih.';toast(j.models.length+' model ditemukan ✓')}
 catch(e){}finally{btn.disabled=false;btn.textContent='🔄 Cek daftar model'}}
async function saveSettings(){const providers={};document.querySelectorAll('[data-p]').forEach(e=>{(providers[e.dataset.p]=providers[e.dataset.p]||{})[e.dataset.f]=e.value.trim()});
 await post('/api/settings',{provider:$('#s_prov').value,providers,cf:cfBody(),image_provider:$('#img_prov').value,gimg:{model:$('#gimg_model').value.trim()},quality:$('#s_q').value,layout:$('#s_lay').value,brand:$('#s_brand').value.trim(),music_volume:+$('#s_mv').value,intro:$('#s_intro').checked,outro:$('#s_outro').checked,outro_title:$('#s_ot').value.trim(),outro_sub:$('#s_os').value.trim()},'Menyimpan…');ST.set=null;toast('Pengaturan tersimpan ✓')}
go('home');
</script></body></html>'''


# ----------------------------------------------------------------------------
# Routes
# ----------------------------------------------------------------------------
@app.errorhandler(Exception)
def on_error(e):
    if isinstance(e, HTTPException):
        return err(e.description, e.code)
    if isinstance(e, AIError):
        return err(str(e), 400)
    traceback.print_exc()
    return err(f"{type(e).__name__}: {e}", 500)


@app.get("/")
def index():
    return Response(HTML, mimetype="text/html")


@app.get("/api/meta")
def api_meta():
    return jsonify({
        "themes": {k: v["label"] for k, v in THEMES.items()},
        "styles": {k: v["label"] for k, v in IMG_STYLES.items()},
        "transitions": TRANSITIONS, "cameras": CAMERAS, "fx": FX_LIST, "grades": GRADES, "cf_models": CF_MODELS,
        "ffmpeg": bool(shutil.which("ffmpeg")),
    })


def masked_settings():
    return load_settings()


@app.get("/api/settings")
def api_settings_get():
    return jsonify(masked_settings())


@app.post("/api/settings")
def api_settings_set():
    d = request.get_json(silent=True) or {}
    s = load_settings()
    for k in ("provider", "quality", "layout", "brand", "music_volume", "intro", "outro", "outro_title", "outro_sub", "image_provider"):
        if k in d:
            s[k] = d[k]
    for pn, pv in (d.get("providers") or {}).items():
        s["providers"].setdefault(pn, {}).update({a: b for a, b in pv.items() if a in ("key", "model", "base_url")})
    if isinstance(d.get("cf"), dict):
        s["cf"].update({a: b for a, b in d["cf"].items() if a in ("account_id", "token", "model", "steps")})
    if isinstance(d.get("gimg"), dict):
        s["gimg"]["model"] = str(d["gimg"].get("model", "")).strip()
    save_settings(s)
    return jsonify({"ok": True})


@app.post("/api/settings/font")
def api_font():
    f = request.files.get("file")
    if not f:
        return err("Pilih file font .ttf / .otf")
    ext = Path(f.filename).suffix.lower()
    if ext not in (".ttf", ".otf"):
        return err("Format font harus .ttf atau .otf")
    base = "font_title" if request.form.get("role") == "title" else "font"  # role=title -> font judul
    for old in (base + ".ttf", base + ".otf"):
        (DATA / old).unlink(missing_ok=True)
    f.save(DATA / (base + ext))
    FONT_PATHS.clear()
    FONT_CACHE.clear()
    return jsonify({"ok": True})


@app.post("/api/models")
def api_models():
    d = request.get_json(silent=True) or {}
    name = d.get("provider", "")
    cfg = load_settings()["providers"].get(name, {})
    key = d.get("key") or cfg.get("key")
    if not key:
        return err("Isi API key dulu.")
    try:
        if name == "gemini":
            ids = gemini_list_models(key, bool(d.get("image")))
            return jsonify({"models": ids})
        else:
            base = (d.get("base_url") or cfg.get("base_url") or "").rstrip("/")
            r = requests.get(base + "/models", headers={"Authorization": f"Bearer {key}"}, timeout=30)
            ids = sorted(m["id"] for m in r.json().get("data", []))
        if r.status_code != 200:
            return err(f"Gagal ambil daftar model ({r.status_code})")
        return jsonify({"models": ids})
    except Exception as e:
        return err(f"Gagal ambil daftar model: {e}")


@app.post("/api/img/test")
def api_img_test():
    d = request.get_json(silent=True) or {}
    S = load_settings()
    if isinstance(d.get("cf"), dict):
        S["cf"].update({a: b for a, b in d["cf"].items() if a in ("account_id", "token", "model", "steps")})
    if d.get("image_provider") in ("cloudflare", "gemini"):
        S["image_provider"] = d["image_provider"]
    if isinstance(d.get("gimg"), dict) and d["gimg"].get("model"):
        S["gimg"]["model"] = d["gimg"]["model"].strip()
    if d.get("gemini_key"):
        S["providers"]["gemini"]["key"] = d["gemini_key"].strip()
    t0 = time.time()
    img = generate_image(S, "simple pencil sketch of a small house on a hill, white background, no text", 1)
    return jsonify({"ok": True, "size": f"{img.width}x{img.height}", "sec": round(time.time() - t0, 1),
                    "model": S["gimg"]["model"] if S["image_provider"] == "gemini" else S["cf"]["model"]})


@app.post("/api/projects/<pid>/ref")
def api_ref(pid):
    f = request.files.get("file")
    if not f:
        return err("Pilih gambar referensi.")
    try:
        im = Image.open(f.stream).convert("RGB")
    except Exception:
        return err("File bukan gambar yang valid.")
    im.thumbnail((1536, 1536))
    name = f"ref_{int(time.time())}.jpg"
    (pdir(pid) / "img").mkdir(exist_ok=True)
    im.save(pdir(pid) / "img" / name, quality=92)
    P = load_project(pid)
    P["ref_image"] = name
    save_project(P)
    return jsonify(project_view(P))


@app.post("/api/projects/<pid>/ref/delete")
def api_ref_del(pid):
    P = load_project(pid)
    P["ref_image"] = None
    save_project(P)
    return jsonify(project_view(P))


def pick_provider(S, name):
    if name in S["providers"]:
        S["provider"] = name
    return S


@app.post("/api/ideas")
def api_ideas():
    d = request.get_json(silent=True) or {}
    S = pick_provider(load_settings(), d.get("provider"))
    lang = d.get("lang", "Indonesia")
    user = (f"Bahasa: {lang}\nDurasi video: ±{d.get('target', 45)} detik\n"
            f"Genre/nuansa yang diinginkan: {d.get('tone') or 'bebas, buat beragam'}\n"
            f"Petunjuk dari pengguna (boleh kosong): {d.get('text') or '-'}\n"
            f"Acak: {random.randint(1000, 9999)}")
    j = extract_json(call_ai(S, IDEA_SYS, user, 1.0))
    ideas = [i for i in j.get("ideas", []) if isinstance(i, dict) and i.get("title")]
    if not ideas:
        raise AIError("AI tidak memberi ide. Coba lagi.")
    return jsonify({"ideas": ideas[:8]})


@app.get("/api/projects")
def api_projects():
    out = []
    for f in sorted(PROJ.glob("*/project.json"), key=lambda p: p.stat().st_mtime, reverse=True):
        try:
            P = json.loads(f.read_text("utf-8"))
            out.append({"id": P["id"], "name": (P.get("plan") or {}).get("title") or P.get("name"),
                        "created": P.get("created"), "scenes": len((P.get("plan") or {}).get("scenes", [])),
                        "has_video": (f.parent / "out.mp4").exists()})
        except Exception:
            pass
    return jsonify(out)


@app.post("/api/projects")
def api_project_new():
    d = request.get_json(silent=True) or {}
    idea = (d.get("idea") or "").strip()
    if not idea:
        return err("Tulis ide cerita dulu, atau minta rekomendasi.")
    o = d.get("opts") or {}
    pid = uuid.uuid4().hex[:10]
    for sub in ("img", "media"):
        (PROJ / pid / sub).mkdir(parents=True, exist_ok=True)
    P = {"id": pid, "name": idea[:50], "created": time.strftime("%Y-%m-%d %H:%M"), "idea": idea,
         "opts": {"target": int(o.get("target") or 45), "lang": o.get("lang") or "Indonesia",
                  "style": o.get("style") or "auto", "tone": o.get("tone") or "", "provider": o.get("provider") or "",
                  "density": o.get("density") if o.get("density") in DENSITY else "padat"},
         "plan": None, "full_audio": None, "bgm": None, "seed": random.randint(1, 2 ** 31 - 1)}
    save_project(P)
    return jsonify(project_view(P))


@app.get("/api/projects/<pid>")
def api_project_get(pid):
    return jsonify(project_view(load_project(pid)))


@app.delete("/api/projects/<pid>")
def api_project_del(pid):
    shutil.rmtree(pdir(pid), ignore_errors=True)
    return jsonify({"ok": True})


def strip_media(plan):
    p = json.loads(json.dumps(plan))
    for s in p["scenes"]:
        for k in ("image", "audio", "acut", "final_prompt", "has_audio", "id"):
            s.pop(k, None)
    return p


@app.post("/api/projects/<pid>/plan")
def api_plan(pid):
    d = request.get_json(silent=True) or {}
    P = load_project(pid)
    S = pick_provider(load_settings(), P["opts"].get("provider"))
    o = P["opts"]
    st = o.get("style", "auto")
    style_txt = IMG_STYLES[st]["label"] if st in IMG_STYLES else "pilihkan yang paling cocok dengan cerita"
    instr = (d.get("instruction") or "").strip()
    sysmsg = (PLAN_SYS.replace("%TRANS%", ", ".join(TRANSITIONS))
              .replace("%THEMES%", ", ".join(THEMES)).replace("%STYLES%", ", ".join(IMG_STYLES))
              .replace("%FX%", ", ".join(FX_LIST)).replace("%GRADES%", ", ".join(GRADES)))
    if instr and P.get("plan"):
        user = ("RENCANA SAAT INI (JSON):\n" + json.dumps(strip_media(P["plan"]), ensure_ascii=False) +
                "\n\nPERMINTAAN REVISI DARI PENGGUNA:\n" + instr +
                "\n\nKeluarkan rencana LENGKAP yang sudah direvisi, struktur JSON sama. "
                f"Bahasa narasi: {o['lang']}. Durasi target: ±{o['target']} detik.")
    else:
        sec = DENSITY.get(o.get("density"), 3.5)
        nsc = max(5, min(30, round(o["target"] / sec)))
        user = (f"IDE CERITA:\n{P['idea']}\n\nPARAMETER:\n- Durasi target: {o['target']} detik\n"
                f"- Jumlah adegan: {nsc} (±1), sekitar {sec:g} detik per adegan, 1 kalimat pendek per adegan\n"
                f"- Bahasa narasi: {o['lang']}\n- Gaya visual: {style_txt}\n"
                f"- Nuansa/genre tambahan: {o.get('tone') or '-'}\n\nBuat rancangan lengkap sekarang.")
    raw = extract_json(call_ai(S, sysmsg, user, 0.85))
    P = load_project(pid)
    P["plan"] = normalize_plan(raw, P, P.get("plan") if instr else None)
    P["name"] = P["plan"]["title"]
    save_project(P)
    return jsonify(project_view(P))


@app.post("/api/projects/<pid>/plan/save")
def api_plan_save(pid):
    d = request.get_json(silent=True) or {}
    plan = d.get("plan")
    P = load_project(pid)
    if not plan or not plan.get("scenes"):
        return err("Rencana kosong.")
    keep = {}
    for s in plan["scenes"]:
        s.pop("final_prompt", None)
        s.pop("has_audio", None)
    for i, s in enumerate(plan["scenes"]):
        s["id"] = i + 1
        s["camera"] = s.get("camera") if s.get("camera") in CAMERAS else "zoom_in"
        s["transition"] = s.get("transition") if s.get("transition") in TRANSITIONS else "fade"
        try:
            s["duration"] = max(1.5, float(s.get("duration") or 5))
        except (TypeError, ValueError):
            s["duration"] = 5.0
        s["fx"] = [f for f in (s.get("fx") or []) if f in FX_LIST][:2]
        s["grade"] = s.get("grade") if s.get("grade") in GRADES else "none"
        s["callout"] = str(s.get("callout") or "")[:24]
        if isinstance(s.get("characters"), str):
            s["characters"] = [x.strip() for x in s["characters"].split(",") if x.strip()]
    if plan.get("theme") not in THEMES:
        plan["theme"] = "dongeng"
    P["plan"] = plan
    P["name"] = plan.get("title") or P["name"]
    save_project(P)
    return jsonify(project_view(P))


def save_upload(pid, sub, f, prefix):
    ext = Path(f.filename or "").suffix.lower() or ".bin"
    name = f"{prefix}_{int(time.time())}{ext}"
    (pdir(pid) / sub).mkdir(exist_ok=True)
    f.save(pdir(pid) / sub / name)
    return name


@app.post("/api/projects/<pid>/scene/<int:sid>/audio")
def api_scene_audio(pid, sid):
    f = request.files.get("file")
    if not f:
        return err("Pilih file audio.")
    name = save_upload(pid, "media", f, f"a{sid}")
    if media_duration(pdir(pid) / "media" / name) <= 0:
        (pdir(pid) / "media" / name).unlink(missing_ok=True)
        return err("File audio tidak terbaca. Coba format mp3 / m4a / wav.")
    P = load_project(pid)
    for s in P["plan"]["scenes"]:
        if s["id"] == sid:
            s["audio"] = name
    save_project(P)
    return jsonify(project_view(P))


@app.post("/api/projects/<pid>/scene/<int:sid>/audio/delete")
def api_scene_audio_del(pid, sid):
    P = load_project(pid)
    for s in P["plan"]["scenes"]:
        if s["id"] == sid:
            s.pop("audio", None)
    save_project(P)
    return jsonify(project_view(P))


@app.post("/api/projects/<pid>/audio/full")
def api_audio_full(pid):
    f = request.files.get("file")
    if not f:
        return err("Pilih file audio narasi.")
    P = load_project(pid)
    name = save_upload(pid, "media", f, "full")
    if media_duration(pdir(pid) / "media" / name) <= 0:
        (pdir(pid) / "media" / name).unlink(missing_ok=True)
        return err("File audio tidak terbaca. Coba format mp3 / m4a / wav.")
    P["full_audio"] = name
    split_full_audio(P)
    save_project(P)
    return jsonify(project_view(P))


@app.post("/api/projects/<pid>/audio/cuts")
def api_audio_cuts(pid):
    d = request.get_json(silent=True) or {}
    durs = [max(1.2, float(x)) for x in d.get("durs", [])]
    P = load_project(pid)
    sc = P["plan"]["scenes"]
    if len(durs) != len(sc) or not P.get("full_audio"):
        return err("Data durasi tidak cocok.")
    t = 0.0
    for s, dd in zip(sc, durs):
        s["acut"] = {"start": round(t, 2), "dur": round(dd, 2)}
        t += dd
    save_project(P)
    return jsonify(project_view(P))


@app.post("/api/projects/<pid>/audio/full/delete")
def api_audio_full_del(pid):
    P = load_project(pid)
    P["full_audio"] = None
    for s in P["plan"]["scenes"]:
        s.pop("acut", None)
    save_project(P)
    return jsonify(project_view(P))


@app.get("/api/projects/<pid>/media/<name>")
def api_media(pid, name):
    p = pdir(pid) / "media" / Path(name).name
    if not p.exists():
        abort(404)
    return send_file(p)


@app.post("/api/projects/<pid>/images/generate")
def api_img_gen(pid):
    d = request.get_json(silent=True) or {}
    k = JOBS.get((pid, "img"))
    if k and k["state"] == "running":
        return err("Pembuatan gambar sedang berjalan.")
    P = load_project(pid)
    if not P.get("plan"):
        return err("Buat rancangan dulu.")
    S = load_settings()
    if S.get("image_provider") == "gemini":
        if not S["providers"]["gemini"].get("key"):
            return err("Isi API key Gemini di ⚙ Pengaturan dulu (dipakai untuk Nano Banana).")
    elif not S["cf"].get("account_id") or not S["cf"].get("token"):
        return err("Isi Cloudflare Account ID & API Token di ⚙ Pengaturan dulu.")
    ids = d.get("ids", "all")
    threading.Thread(target=images_job, args=(pid, ids, bool(d.get("force"))), daemon=True).start()
    time.sleep(0.2)
    return jsonify({"ok": True})


@app.get("/api/projects/<pid>/images/status")
def api_img_status(pid):
    return jsonify(job_get(pid, "img"))


@app.post("/api/projects/<pid>/scene/<int:sid>/image")
def api_scene_image(pid, sid):
    f = request.files.get("file")
    if not f:
        return err("Pilih gambar.")
    try:
        im = Image.open(f.stream).convert("RGB")
    except Exception:
        return err("File bukan gambar yang valid.")
    name = f"s{sid}_up{int(time.time())}.jpg"
    (pdir(pid) / "img").mkdir(exist_ok=True)
    im.save(pdir(pid) / "img" / name, quality=93)
    P = load_project(pid)
    for s in P["plan"]["scenes"]:
        if s["id"] == sid:
            s["image"] = name
    save_project(P)
    return jsonify(project_view(P))


@app.get("/api/projects/<pid>/img/<name>")
def api_img(pid, name):
    p = pdir(pid) / "img" / Path(name).name
    if not p.exists():
        abort(404)
    return send_file(p)


@app.post("/api/projects/<pid>/bgm")
def api_bgm(pid):
    f = request.files.get("file")
    if not f:
        return err("Pilih file musik.")
    name = save_upload(pid, "media", f, "bgm")
    if media_duration(pdir(pid) / "media" / name) <= 0:
        (pdir(pid) / "media" / name).unlink(missing_ok=True)
        return err("File musik tidak terbaca.")
    P = load_project(pid)
    P["bgm"] = name
    save_project(P)
    return jsonify(project_view(P))


@app.post("/api/projects/<pid>/bgm/delete")
def api_bgm_del(pid):
    P = load_project(pid)
    P["bgm"] = None
    save_project(P)
    return jsonify(project_view(P))


@app.post("/api/projects/<pid>/render")
def api_render(pid):
    k = JOBS.get((pid, "render"))
    if k and k["state"] == "running":
        return err("Render sedang berjalan.")
    P = load_project(pid)
    if not P.get("plan"):
        return err("Buat rancangan dulu.")
    threading.Thread(target=render_job, args=(pid,), daemon=True).start()
    time.sleep(0.2)
    return jsonify({"ok": True})


@app.get("/api/projects/<pid>/render/status")
def api_render_status(pid):
    j = dict(job_get(pid, "render"))
    j["has_video"] = (pdir(pid) / "out.mp4").exists()
    return jsonify(j)


@app.get("/api/projects/<pid>/video")
def api_video(pid):
    p = pdir(pid) / "out.mp4"
    if not p.exists():
        abort(404)
    title = re.sub(r"[^\w\- ]+", "", (load_project(pid).get("name") or "cerita"))[:40].strip() or "cerita"
    return send_file(p, mimetype="video/mp4", as_attachment=request.args.get("dl") == "1",
                     download_name=f"{title}.mp4", conditional=True)


if __name__ == "__main__":
    print("Studio Cerita berjalan di http://127.0.0.1:5000")
    app.run(host="0.0.0.0", port=5000, debug=False, threaded=True)
