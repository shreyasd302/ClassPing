"""FastAPI webhook. Default is dry-run; set WHATSAPP_SEND_ENABLED=true for live replies."""
import hashlib
import hmac
import json
import logging
import os
from pathlib import Path

from fastapi import FastAPI, HTTPException, Query, Request, UploadFile, File
from fastapi.responses import PlainTextResponse, HTMLResponse
import tempfile
import shutil
from registration import connect, process_message
from whatsapp import WhatsAppClient
from parser import import_file, normalize

logger = logging.getLogger(__name__)
ROOT = Path(__file__).resolve().parent
DB_PATH = os.getenv('CLASSPING_DB', str(ROOT / 'classping.db'))
CLASSES_PATH = os.getenv('CLASSPING_CLASSES', str(ROOT / 'classes.csv'))
app = FastAPI(title='ClassPing WhatsApp Bot')

@app.get('/health')
def health():
    return {'ok': True}

@app.get('/', response_class=HTMLResponse)
def mobile_simulator():
    """Serves responsive mobile UI with clean zero-default initial state."""
    default_classes_json = "[]"

    return f"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<title>ClassPing Mobile</title>
<style>
  :root {{ --primary: #1E3A8A; --bg: #F1F5F9; --card: #FFFFFF; --badge-bg: #FEF3C7; --badge-text: #92400E; }}
  * {{ box-sizing: border-box; margin: 0; padding: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, sans-serif; }}
  body {{ background: var(--bg); color: #0F172A; padding: 16px; max-width: 480px; margin: 0 auto; min-height: 100vh; position: relative; }}
  .header {{ margin-bottom: 16px; }}
  .header h1 {{ font-size: 26px; color: var(--primary); font-weight: 800; }}
  .header p {{ color: #64748B; font-size: 14px; }}
  .card {{ background: var(--card); border-radius: 16px; padding: 16px; margin-bottom: 16px; box-shadow: 0 2px 8px rgba(0,0,0,0.06); border: 1px solid #E2E8F0; }}
  .card-title {{ font-size: 15px; font-weight: 700; margin-bottom: 12px; }}
  .field-row {{ display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }}
  .field-row label {{ font-size: 14px; color: #334155; }}
  select {{ padding: 8px 12px; border-radius: 8px; border: 1px solid #CBD5E1; font-size: 14px; background: #FFF; }}
  .btn {{ width: 100%; padding: 12px; border-radius: 10px; font-size: 14px; font-weight: 600; cursor: pointer; text-align: center; border: none; margin-bottom: 8px; }}
  .btn-primary {{ background: var(--primary); color: #FFF; }}
  .btn-outline {{ background: #FFF; color: #DC2626; border: 1.5px solid #DC2626; }}
  .btn-tonal {{ background: #E0E7FF; color: var(--primary); }}
  .class-item {{ background: #FFF; border-radius: 14px; padding: 14px; margin-bottom: 10px; border: 1px solid #E2E8F0; box-shadow: 0 1px 3px rgba(0,0,0,0.04); }}
  .class-header {{ display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; }}
  .course-name {{ font-size: 16px; font-weight: 700; }}
  .room-badge {{ background: var(--badge-bg); color: var(--badge-text); font-weight: 800; font-size: 13px; padding: 5px 12px; border-radius: 20px; border: 1px solid #FDE68A; }}
  .class-details {{ font-size: 13px; color: #64748B; display: flex; justify-content: space-between; }}

  /* In-App Heads-up Notification Banner */
  #notificationBanner {{
    display: none;
    position: fixed;
    top: 12px;
    left: 12px;
    right: 12px;
    max-width: 456px;
    margin: 0 auto;
    background: #0F172A;
    color: #FFFFFF;
    border-radius: 18px;
    padding: 16px;
    box-shadow: 0 10px 25px rgba(0,0,0,0.3);
    z-index: 99999;
    border: 1px solid #334155;
    animation: slideDown 0.3s cubic-bezier(0.16, 1, 0.3, 1);
  }}
  @keyframes slideDown {{
    from {{ transform: translateY(-100%); opacity: 0; }}
    to {{ transform: translateY(0); opacity: 1; }}
  }}
  .notif-sub {{ font-size: 11px; color: #94A3B8; text-transform: uppercase; letter-spacing: 0.5px; margin-bottom: 4px; display: flex; justify-content: space-between; }}
  .notif-title {{ font-size: 16px; font-weight: 800; color: #38BDF8; margin-bottom: 6px; }}
  .notif-room {{ background: #FEF3C7; color: #92400E; font-size: 14px; font-weight: 800; padding: 4px 10px; border-radius: 8px; display: inline-block; margin-bottom: 6px; }}
  .notif-body {{ font-size: 13px; color: #E2E8F0; line-height: 1.4; }}
</style>
</head>
<body>

  <!-- Floating Heads-Up Notification Banner -->
  <div id="notificationBanner" onclick="hideNotification()">
    <div class="notif-sub">
      <span>🔔 CLASSPING REMINDER • NOW</span>
      <span style="cursor:pointer;">✕</span>
    </div>
    <div id="notifTitle" class="notif-title">📚 Class Reminder</div>
    <div><span id="notifRoom" class="notif-room">📍 CLASSROOM: F01</span></div>
    <div id="notifBody" class="notif-body">Starts in 30 minutes</div>
  </div>

  <div class="header">
    <h1>ClassPing</h1>
    <p>Classroom Reminders & Timetable</p>
  </div>

  <div class="card">
    <div class="card-title">📅 Timetable & Upload</div>
    <p id="sourceLabel" style="font-size: 13px; color: #475569; margin-bottom: 10px;">No timetable loaded yet</p>
    <input type="file" id="fileInput" accept=".pdf,.xlsx,.xlsm,.csv,.json" style="display:none;" onchange="handleFileUpload(event)">
    <button class="btn btn-tonal" onclick="document.getElementById('fileInput').click()">📂 Upload Timetable (PDF / Excel / CSV)</button>
    <button id="resetBtn" class="btn btn-outline" style="display:none;" onclick="resetTimetable()">Clear Timetable</button>
    <div id="uploadStatus" style="display:none; font-size: 12px; color: #0284C7; margin-top: 6px;"></div>
  </div>

  <div class="card">
    <div class="card-title">⏰ Reminder Settings</div>
    <div class="field-row">
      <label>Core Section:</label>
      <select id="sectionSelect" onchange="renderClasses()">
        <option value="A" selected>Section A</option>
        <option value="B">Section B</option>
        <option value="C">Section C</option>
        <option value="D">Section D</option>
      </select>
    </div>
    <div class="field-row">
      <label>Remind Lead Time:</label>
      <select id="leadSelect">
        <option value="15">15 minutes</option>
        <option value="30" selected>30 minutes</option>
        <option value="45">45 minutes</option>
        <option value="60">60 minutes</option>
      </select>
    </div>
    <button class="btn btn-primary" onclick="triggerTestNotification()">🔔 Test Reminder with Classroom</button>
  </div>

  <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px;">
    <h3 id="scheduleTitle" style="font-size: 17px; font-weight: 700;">Upcoming Classes</h3>
    <span id="classCount" style="font-size: 13px; color: #64748B; font-weight: 600;">0 classes</span>
  </div>

  <div id="classList"></div>

<script>
  let allClasses = [];

  function init() {{
    if (allClasses.length === 0) {{
      document.getElementById('sourceLabel').innerText = 'No timetable loaded yet';
      document.getElementById('resetBtn').style.display = 'none';
      document.getElementById('classList').innerHTML = '<div style="text-align:center; padding:36px 16px; color:#64748B; background:#FFF; border-radius:14px; border:1px dashed #CBD5E1;"><div style="font-size:32px; margin-bottom:8px;">📂</div><strong>No timetable loaded</strong><p style="font-size:13px; margin-top:4px;">Tap <b>Upload Timetable</b> above to load your schedule and activate automated class reminders.</p></div>';
      document.getElementById('classCount').innerText = '0 classes';
    }} else {{
      document.getElementById('sourceLabel').innerText = `Timetable Loaded (${{allClasses.length}} classes)`;
      document.getElementById('resetBtn').style.display = 'block';
      document.getElementById('resetBtn').innerText = 'Clear Timetable';
      renderClasses();
    }}
  }}

  function renderClasses() {{
    if (allClasses.length === 0) {{
      init();
      return;
    }}
    const sec = document.getElementById('sectionSelect').value;
    const filtered = allClasses.filter(c => (c.group || '').toUpperCase() === sec && c.room);
    document.getElementById('classCount').innerText = `${{filtered.length}} classes for Section ${{sec}}`;
    const list = document.getElementById('classList');
    list.innerHTML = '';
    
    if (filtered.length === 0) {{
      list.innerHTML = '<div style="text-align:center; padding:30px; color:#64748B; background:#FFF; border-radius:14px;">No confirmed classes for Section ' + sec + '. Check other sections or electives.</div>';
      return;
    }}

    filtered.forEach(c => {{
      const div = document.createElement('div');
      div.className = 'class-item';
      div.innerHTML = `
        <div class="class-header">
          <span class="course-name">${{c.course_code}} (${{c.group}})</span>
          <span class="room-badge">📍 Room ${{c.room}}</span>
        </div>
        <div class="class-details">
          <span>🕒 ${{c.start}} – ${{c.end}} IST</span>
          <span>📅 ${{c.date}}</span>
        </div>
      `;
      list.appendChild(div);
    }});
  }}

  async function handleFileUpload(e) {{
    const file = e.target.files[0];
    if (!file) return;
    const statusDiv = document.getElementById('uploadStatus');
    statusDiv.style.display = 'block';
    statusDiv.style.color = '#0284C7';
    statusDiv.innerText = `⏳ Uploading and parsing ${{file.name}}...`;

    const form = new FormData();
    form.append('file', file);

    try {{
      const res = await fetch('/api/upload-timetable', {{ method: 'POST', body: form }});
      const data = await res.json();
      if (res.ok && data.classes && data.classes.length > 0) {{
        allClasses = data.classes;
        document.getElementById('sourceLabel').innerText = `Uploaded: ${{file.name}} (${{allClasses.length}} classes)`;
        document.getElementById('resetBtn').style.display = 'block';
        statusDiv.style.color = '#16A34A';
        statusDiv.innerText = `✅ Successfully loaded ${{data.count}} classes!`;
        renderClasses();
      }} else {{
        statusDiv.style.color = '#DC2626';
        statusDiv.innerText = `❌ Parse failed: ${{data.detail || 'No class entries could be recognized'}}`;
        alert('Upload issue: ' + (data.detail || 'Could not parse timetable'));
      }}
    }} catch (err) {{
      statusDiv.style.color = '#DC2626';
      statusDiv.innerText = `❌ Error: ${{err.message}}`;
      alert('Error uploading file: ' + err.message);
    }}
  }}

  function resetTimetable() {{
    allClasses = [];
    document.getElementById('uploadStatus').style.display = 'none';
    init();
  }}

  let notifTimeout = null;
  function triggerTestNotification() {{
    const sec = document.getElementById('sectionSelect').value;
    const lead = document.getElementById('leadSelect').value;
    
    // Pick first upcoming class for selected section to get actual course and room
    const filtered = allClasses.filter(c => (c.group || '').toUpperCase() === sec && c.room);
    const sampleClass = filtered.length > 0 ? filtered[0] : {{ course_code: 'NEGA', room: 'F01', start: '08:00', end: '11:00' }};

    const title = `📚 ${{sampleClass.course_code}} starts in ${{lead}} mins!`;
    const roomText = `📍 CLASSROOM: ${{sampleClass.room}}`;
    const bodyText = `Time: ${{sampleClass.start}} – ${{sampleClass.end}} IST • Section: ${{sec}}`;

    // 1. Play soft audio chime using Web Audio
    try {{
      const audioCtx = new (window.AudioContext || window.webkitAudioContext)();
      const osc = audioCtx.createOscillator();
      const gain = audioCtx.createGain();
      osc.connect(gain);
      gain.connect(audioCtx.destination);
      osc.type = 'sine';
      osc.frequency.setValueAtTime(587.33, audioCtx.currentTime); // D5
      osc.frequency.setValueAtTime(880.00, audioCtx.currentTime + 0.1); // A5
      gain.gain.setValueAtTime(0.3, audioCtx.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.01, audioCtx.currentTime + 0.4);
      osc.start();
      osc.stop(audioCtx.currentTime + 0.4);
    }} catch(e) {{}}

    // 2. Vibrate phone
    if ("vibrate" in navigator) {{
      try {{ navigator.vibrate([200, 100, 200]); }} catch(e) {{}}
    }}

    // 3. Show Heads-Up Banner on phone screen
    const banner = document.getElementById('notificationBanner');
    document.getElementById('notifTitle').innerText = title;
    document.getElementById('notifRoom').innerText = roomText;
    document.getElementById('notifBody').innerText = bodyText;
    banner.style.display = 'block';

    if (notifTimeout) clearTimeout(notifTimeout);
    notifTimeout = setTimeout(() => {{ banner.style.display = 'none'; }}, 6000);

    // 4. Try browser system notification if supported
    if ("Notification" in window && Notification.permission === "granted") {{
      try {{
        new Notification(title, {{
          body: `${{roomText}}\\n${{bodyText}}`,
          icon: 'https://cdn-icons-png.flaticon.com/512/3135/3135755.png'
        }});
      }} catch(e) {{}}
    }} else if ("Notification" in window && Notification.permission !== "denied") {{
      Notification.requestPermission();
    }}
  }}

  function hideNotification() {{
    document.getElementById('notificationBanner').style.display = 'none';
  }}

  // Run on page load
  init();
</script>
</body>
</html>"""

@app.get('/api/timetable')
def get_timetable():
    """Endpoint for Android APK to fetch or sync latest timetable updates."""
    import csv
    if not os.path.exists(CLASSES_PATH):
        raise HTTPException(status_code=404, detail='Timetable not found')
    with open(CLASSES_PATH, 'r', encoding='utf-8') as f:
        return list(csv.DictReader(f))

@app.post('/api/upload-timetable')
async def upload_timetable(file: UploadFile = File(...)):
    """Receives PDF, Excel (.xlsx), CSV, or JSON timetable and returns parsed classes."""
    import csv
    import json
    orig_name = file.filename or 'uploaded'
    suffix = Path(orig_name).suffix.lower()
    if suffix not in ('.xlsx', '.xlsm', '.pdf', '.csv', '.json'):
        raise HTTPException(
            status_code=400,
            detail=f'Unsupported file format: {suffix}. Supported formats: .xlsx, .pdf, .csv, .json'
        )

    with tempfile.NamedTemporaryFile(delete=False, suffix=suffix) as tmp:
        shutil.copyfileobj(file.file, tmp)
        tmp_path = Path(tmp.name)

    try:
        if suffix == '.json':
            content = tmp_path.read_text(encoding='utf-8')
            data = json.loads(content)
            if not isinstance(data, list):
                raise ValueError('JSON file must be an array of class objects')
            return {'count': len(data), 'classes': data}

        elif suffix == '.csv':
            with open(tmp_path, 'r', encoding='utf-8') as f:
                reader = csv.DictReader(f)
                rows = list(reader)
            return {'count': len(rows), 'classes': rows}

        else:
            # Excel or PDF layout parser
            extracted, warnings = import_file(tmp_path)
            normalized = normalize(extracted)
            for r in normalized:
                if 'review_required' not in r:
                    r['review_required'] = 'NO' if r.get('room') else 'YES'
            if not normalized:
                detail_msg = f"No classes could be recognized from {orig_name}. "
                if warnings:
                    detail_msg += warnings[0]
                else:
                    detail_msg += "If this PDF is an image/scan, please export it as an Excel (.xlsx) or CSV file."
                raise HTTPException(status_code=422, detail=detail_msg)
            return {
                'count': len(normalized),
                'warnings': warnings[:50],
                'classes': normalized
            }
    except Exception as exc:
        raise HTTPException(status_code=422, detail=f'Failed to parse {orig_name}: {exc}')
    finally:
        if tmp_path.exists():
            tmp_path.unlink()

@app.get('/webhook', response_class=PlainTextResponse)
def verify_webhook(
    mode: str = Query(default='', alias='hub.mode'),
    token: str = Query(default='', alias='hub.verify_token'),
    challenge: str = Query(default='', alias='hub.challenge'),
):
    expected = os.getenv('WHATSAPP_VERIFY_TOKEN', '')
    if mode != 'subscribe' or not expected or not hmac.compare_digest(token, expected):
        raise HTTPException(status_code=403, detail='Webhook verification failed')
    return challenge

@app.post('/webhook')
async def incoming_webhook(request: Request):
    raw = await request.body()
    secret = os.getenv('WHATSAPP_APP_SECRET', '')
    if not secret:
        raise HTTPException(status_code=503, detail='WHATSAPP_APP_SECRET is not configured')
    supplied = request.headers.get('x-hub-signature-256', '')
    expected = 'sha256=' + hmac.new(secret.encode(), raw, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(supplied, expected):
        raise HTTPException(status_code=403, detail='Invalid signature')
    try: payload=json.loads(raw)
    except json.JSONDecodeError: raise HTTPException(status_code=400, detail='Invalid JSON')
    client = WhatsAppClient()
    with connect(DB_PATH) as db:
        for entry in payload.get('entry', []):
            for change in entry.get('changes', []):
                val = change.get('value', {})
                for msg in val.get('messages', []):
                    phone = msg.get('from')
                    msg_id = msg.get('id')
                    if not phone: continue
                    mtype = msg.get('type')
                    if mtype == 'text':
                        body = msg.get('text', {}).get('body', '')
                    elif mtype == 'interactive':
                        inter=msg.get('interactive', {})
                        body=inter.get('button_reply', {}).get('id') or inter.get('list_reply', {}).get('id', '')
                    else:
                        body = 'MENU'
                    answer = process_message(db,phone,body,CLASSES_PATH,message_id=msg_id)
                    if answer:
                        try: client.send_text(phone,answer)
                        except Exception:
                            logger.exception('Reply failed for %s; check delivery', phone[-4:])
    return {'status':'ok'}
