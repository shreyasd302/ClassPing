# ClassPing — BITSoM timetable parser and reminder preview

This is a **local, non-sending MVP**. It parses either the supplied `.xlsx` timetable or the text-based `.pdf` timetable into the same CSV structure, and shows which WhatsApp reminders would be due. It does **not** connect to WhatsApp or send live messages yet.

## Setup

Python 3.10+ recommended.

```bash
pip install artifact-tool pymupdf
```

## Convert your uploaded timetables

```bash
python parser.py "Term 3.xlsx" "Term 2, Block 10 & 11.pdf" --output classes.csv --warnings warnings.txt
```

Inspect `warnings.txt` and review flagged entries in `classes.csv` before importing into a notification database. Date mismatches, missing/ambiguous room codes, and unrecognized content should not trigger reminders.

## Try a mock reminder

```bash
python reminders.py classes.csv students_example.csv --at "2026-11-23 07:30"
```

- Students opt in and choose reminder lead time in minutes.
- Core-section classes `_A`–`_D` are matched by the student section.
- Elective classes `_E`–`_H`, `_X`–`_Y` need explicit `COURSE:GROUP` enrollment (semicolon-delimited).
- Courses without a suffix need explicit `course_codes` enrollment.
- The engine uses Asia/Kolkata and ignores entries with `review_required=YES`.

## Still needed before production

1. An admin screen to upload/preview/approve parsed timetables and resolve flagged cells.
2. A proper enrollment database (students, course groups, approved class events, opt-in status).
3. Meta WhatsApp Cloud API webhook, approved reminder templates, opt-in/STOP handling.
4. A reliable minute scheduler and persistent send-state/idempotency keys, so deployment restarts never duplicate reminders.
5. Support scanned/image-only PDFs with OCR plus mandatory human review, and additional spreadsheet layouts through format adapters.

**Caveat:** This parser was built against the *two supplied BITSoM layouts*. A different college timetable format may need a new format-specific adapter. It does not infer students' elective selections or invent missing rooms.

---

## Step 2 — WhatsApp registration and scheduler (added)

This repository now includes an **inbound WhatsApp registration bot**, SQLite storage, a webhook, and a reminder scheduler. All outbound messaging is **DRY RUN by default**. The bot is **not connected to a live WhatsApp account**.

### Test registration locally (no Meta account needed)

```bash
python demo.py
```

Try: `HI`, `A`, `START`, `30`, `TODAY`, `STATUS`, `ELECTIVES`, `ADD ENFD:X`, `STOP`.

The prototype assumes an A/B/C/D core section plus explicit enrollment in additional timetable groups. For electives involving multiple possible section codes, students must add the *specific* course:group combination from the current timetable.

### Run tests

```bash
python -m unittest -v test_registration.py
```

### Preview reminder sending

```bash
python scheduler.py --db demo.db --at '2026-11-23 07:30'
```

This previews an approved-template payload for any opted-in Section A student; no WhatsApp messages are sent. The scheduler ignores class entries marked `review_required=YES`.

### Deploy with WhatsApp Cloud API (later)

1. Create a Meta Business app with WhatsApp Cloud API, note the phone number ID and access token.
2. Create and approve an **appropriate utility reminder template** named `class_reminder_v1` (or update the environment variable), language `en_US`, with this body:

   `📚 Your {{1}} class begins at {{2}} in room {{3}}. This is your {{4}}-minute reminder. Reply STOP to opt out.`

   The four numbered placeholders must match the parameter order in `whatsapp.py`. Approval/category are determined by Meta, not guaranteed by this code.
3. Install API dependencies: `pip install -r requirements.txt`.
4. Set environment variables from `.env.example`. Use a long private verification token, app secret, token, number ID, and **persistent** DB storage. Never commit real credentials.
5. Start the API: `uvicorn app:app --host 0.0.0.0 --port 8000`.
6. Expose a public HTTPS URL for `/webhook`, then register it in the Meta developer portal and subscribe to WhatsApp message events. GET handles verification; POST validates the signature using `WHATSAPP_APP_SECRET`.
7. After testing end-to-end, set `WHATSAPP_SEND_ENABLED=true`. This also enables registration replies. Free-form replies are only permitted in the appropriate WhatsApp customer-service window; proactive reminders use the approved template.
8. Arrange an always-on cron/worker to run `python scheduler.py` once per minute using the same DB/classes volume. Do not depend on a web host that sleeps or uses ephemeral filesystem storage.

**Operational notes:** Accepted outbound API requests are marked `submitted`, not confirmed delivered. Webhook delivery status reconciliation, retry handling, approval/admin upload flow, and more PDF/Excel layout adapters are production TODOs. A `pending` send is deliberately retained if an API call errors; investigate its delivery state before retrying, because the provider may have accepted it. Do not run multiple independent scheduler replicas on separate SQLite files. Inbound webhook processing persists receipt before replying, so a failed outbound reply isn't retried automatically. Review errors in logs.

**Data privacy:** Store student phone numbers only with opt-in and provide `STOP`; restrict access to the database and make a retention/deletion policy before broad deployment.

---

## Step 3 — ClassPing Native Android APK (No WhatsApp Needed)

Instead of relying on Meta WhatsApp Cloud API (which requires business approvals, per-message fees, template reviews, and external server uptime), you can now build and distribute the **ClassPing Android App**.

### Why the Android App is better:
1. **Prominent Classroom Number:** Notifications display the classroom number in bold (e.g. `📍 CLASSROOM: F01`) directly on the lockscreen and status bar.
2. **100% Offline & Reliable:** Timetables are bundled in `assets/classes.json`. Uses Android hardware alarms (`AlarmManager.setExactAndAllowWhileIdle`), firing on-time even in airplane mode or with poor network connectivity.
3. **Zero Operational Costs:** No Meta WhatsApp fees, no student phone number collection, and zero backend maintenance required.
4. **Boot Resilient:** The `BootReceiver` automatically restores all class alarms whenever the phone reboots.
5. **Interactive UI:** Students can select their Section (A, B, C, D), choose Electives from a checklist, adjust reminder lead times (15, 30, 45, 60 mins), and preview today's room numbers anytime.

### How to Build the APK

#### Option A — Automated GitHub Build (No Local Android Setup Needed)
1. Push this project to GitHub.
2. Go to the **Actions** tab in your repository.
3. The `Build ClassPing APK` workflow runs automatically and produces `ClassPing-Debug-APK`.
4. Download the `app-debug.apk` directly onto any Android phone and install!

#### Option B — Android Studio
1. Open Android Studio and choose **Open an Existing Project**.
2. Select the `android/` directory.
3. Let Gradle sync dependencies.
4. Go to **Build** > **Build Bundle(s) / APK(s)** > **Build APK(s)**.

#### Option C — Command Line
```bash
cd android
./gradlew assembleDebug    # On Linux/macOS
gradlew.bat assembleDebug  # On Windows
```
The APK is generated at `android/app/build/outputs/apk/debug/app-debug.apk`.

### Updating the Timetable in the App

Students can update and manage their timetable in two ways:

#### 1. In-App Direct Upload (Excel, PDF, CSV, JSON)
Students can tap **"📂 Upload Timetable"** right from the Android app dashboard:
* **Direct On-Device Parsing (CSV / JSON):** 100% offline. Students can export their schedule as `.csv` or `.json` and load it immediately without needing a server or internet connection.
* **Excel (.xlsx) & PDF Timetables:** The app connects to the ClassPing parser service (`/api/upload-timetable`) to extract the exact room numbers, blocks, sections, and dates from the collegiate PDF/Excel layouts.
* **Persistent Storage:** The uploaded timetable is saved securely to the app's internal storage (`custom_classes.json`), replacing the default timetable.
* **Instant Alarm Rescheduling:** All class alarms and lockscreen reminder notifications are automatically cleared and rescheduled for the newly uploaded timetable with their respective classroom numbers.
* **Reset Anytime:** A **"Reset"** button allows reverting to the original default timetable in one tap.

#### 2. Pre-bundling a New Master Timetable (Admin / Developer)
When a new term timetable is published, convert and bundle it:
```bash
python parser.py new_term.xlsx --output classes.csv
python export_json.py
```
This automatically updates `classes.json` and copies it into `android/app/src/main/assets/classes.json`.
