# myfit — Health Connect & Huawei-no-GMS integration research
Date: 2026-12-13 · Web research only · Target devices: Pixel 11 Pro (Android 14+ native Health Connect) and Huawei phones on HarmonyOS 4.3 (EMUI-line, Android 12 / API 31 base, apk-only sideload, no GMS, no Huawei developer account).

Confidence tags: **[HIGH]** = official doc verified this session; **[MED]** = official doc seen indirectly or strong community consensus; **[LOW]** = inference, needs on-device test.

---

## A) Health Connect (Pixel 11 Pro path)

### A.1 Artifact & versions
- Coordinate: `androidx.health.connect:connect-client` (Google Maven, `maven.google.com`). **[HIGH]**
- Current **stable: 1.1.0** (published 2026-08-26 per the AndroidX releases table). Latest prerelease: `1.2.0-alpha06`. Verified against Google Maven `maven-metadata.xml` (fetched directly this session). **[HIGH]**
- `implementation("androidx.health.connect:connect-client:1.1.0")` — for 1.1.0+ you need `compileSdk = 36` and AGP ≥ 8.9.1. **[HIGH]** (get-started guide)
- SDK minSdk = 26; the standalone Health Connect **app** requires Android 9 (API 28)+. **[HIGH]**

### A.2 Availability / delivery model
- **Android 14+ (API 34): Health Connect is a platform module** — part of the OS, cannot be uninstalled, settings entry at Settings → Privacy → Health Connect. Pixel 11 Pro: zero setup. **[HIGH]**
- **Android 13 and lower (incl. the Android 12/API 31 base of HarmonyOS 4.3 *if* GMS existed): Health Connect is a separate APK** `com.google.android.apps.healthdata` from the Play Store, and it **requires Google Play services**. No GMS → Health Connect is not available, even by sideloading the APK (it depends on GMS components). Official availability page: "requires … Android 9+ **with Google Play services installed**". **[HIGH]**
- Features gated to the system module (Android 14+) do **not** work on the Android 13 APK even when updated (e.g., on-device step counting needs Android 14 + SDK-extension ≥ 20). **[HIGH]**
- Not supported in work profiles. **[HIGH]**

### A.3 Permissions model
Three layers **[HIGH]** (get-started guide, developer.android.com/health-and-fitness/health-connect/get-started):
1. **Manifest `<uses-permission>`** with `android.permission.health.*` strings, e.g. `READ_STEPS`, `WRITE_STEPS`, `READ_DISTANCE`, `READ_TOTAL_CALORIES_BURNED`, `READ_BASAL_METABOLIC_RATE`, `READ_NUTRITION`, `WRITE_NUTRITION`, `READ_HYDRATION`, `WRITE_HYDRATION`, `READ_WEIGHT`, `WRITE_WEIGHT`, plus special: `READ_HEALTH_DATA_HISTORY` (>30 days history) and `READ_HEALTH_DATA_IN_BACKGROUND` (background reads). Full list verifiable in platform `android.health.connect.HealthPermissions` (API 35 sources; 85 constants).
   - Note: the prompt's `ACTION_HEALTH_VIEW_DATA`-style string is **not** a permission. The intent constants are: `HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS` (= `androidx.health.ACTION_HEALTH_CONNECT_SETTINGS`) to open Health Connect settings, and on API 34+ `android.health.connect.action.HEALTH_HOME_SETTINGS` / framework `HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS`. **[HIGH]**
2. **Rationale activity**: `<activity>` with intent-filter `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` (+ API 34 `activity-alias` for `android.intent.action.VIEW_PERMISSION_USAGE`, category `android.intent.category.HEALTH_PERMISSIONS`). On API 34+ manifest declarations of health permissions become optional in some flows, but declaring them is still the documented, compatible approach. **[HIGH]**
3. **Runtime grant via Health Connect's own permission screen** — not `requestPermissions()`. Build `setOf(HealthPermission.getReadPermission(StepsRecord::class), …)`, check `client.permissionController.getGrantedPermissions()`, launch `PermissionController.createRequestPermissionResultContract()`. Re-check before every access (user can revoke anytime). **[HIGH]**
- `<queries><package android:name="com.google.android.apps.healthdata"/></queries>` needed for `HealthConnectClient.getSdkStatus(context)` availability check. **[HIGH]**
- Play distribution caveat: read access to Health Connect data types requires **declaration in Play Console** (data-type access request). Sideload/dev builds are unrestricted. **[HIGH]**

### A.4 Records relevant to myfit
All record classes in `androidx.health.connect.client.records`, written via `client.insertRecords(listOf(...))` with `Metadata.userRecorded()` or `Metadata.autoRecorded(...)`. **[HIGH]**

| Need | Record / API | Permissions | Notes |
|---|---|---|---|
| Daily steps aggregate | `StepsRecord`, read via `client.aggregate(AggregateRequest(metrics = setOf(StepsRecord.COUNT_TOTAL), timeRangeFilter = TimeRangeFilter.between(dayStart, dayEnd)))` | `READ_STEPS` | **Use `aggregate()`, not `readRecords()`, for cumulative types to avoid double counting across sources.** Official doc recommendation. **[HIGH]** |
| Distance | `DistanceRecord` → `DistanceRecord.DISTANCE_TOTAL` aggregate | `READ_DISTANCE` | Same aggregate pattern. **[HIGH]** |
| Total calories | `TotalCaloriesBurnedRecord` → `TOTAL_CALORIES_TOTAL` | `READ_TOTAL_CALORIES_BURNED` | Interval record; aggregate daily. **[HIGH]** |
| Active calories (optional split) | `ActiveCaloriesBurnedRecord` → `ACTIVE_CALORIES_TOTAL` | `READ_ACTIVE_CALORIES_BURNED` | Total − active ≈ resting+BMR. **[HIGH]** |
| BMR | `BasalMetabolicRateRecord` (instantaneous, `basalMetabolicRate: EnergyDensity` kcal/day) | `READ_BASAL_METABOLIC_RATE` (+`WRITE_…` to publish your computed Mifflin BMR) | Sparse — rarely provided by sources; treat as optional, fall back to your own formula (see C). **[HIGH]** for API, **[MED]** for real-world data availability |
| Weight / body comp | `WeightRecord` (interval, kg), also `BodyFatPercentageRecord`, `LeanBodyMassRecord`, `BodyWaterMassRecord` | `READ/WRITE_WEIGHT` etc. | Writing `WeightRecord` with `userRecorded` metadata is the documented pattern for a manual weigh-in. **[HIGH]** |
| Hydration | `HydrationRecord` (interval, `volume: Volume`, aggregate `VOLUME_TOTAL`) | `READ_HYDRATION` / `WRITE_HYDRATION` | Reference page says "Added in 1.1.0" for the record class; permissions exist in platform API 35. Works on Android 14+; on the Android 13 APK availability depends on APK version. **[HIGH]** for API existence; **[MED]** for floor version on pre-14 devices |
| Nutrition log | `NutritionRecord` (interval; `ENERGY_TOTAL`, macros incl. `PROTEIN_TOTAL`, `CARBS_TOTAL`, `FAT_TOTAL`, ~40 nutrients, `mealType`, plus `grocery` product fields) | `READ_NUTRITION` / `WRITE_NUTRITION` | Listed in official data-types table with both permissions; platform API 35 has the NUTRITION permission category. Newest/biggest record type — **check `client.features.getFeatureStatus(...)` and test on the Android 13 APK path before relying on it**; expect gaps on older Health Connect app versions. **[HIGH]** API exists in 1.1.0; **[MED]** practical device coverage |
| Read history | Default read window = 30 days before first permission grant; beyond that request `android.permission.health.READ_HEALTH_DATA_HISTORY` (gated feature `FEATURE_READ_HEALTH_DATA_HISTORY`). | | **[HIGH]** |
| Background reads | `FEATURE_READ_HEALTH_DATA_IN_BACKGROUND` + `READ_HEALTH_DATA_IN_BACKGROUND` permission; check via `client.features.getFeatureStatus(...)`. | | **[HIGH]** |

### A.5 Backup / restore
- There is **no third-party app-facing restore API and no `android.permission.health.RESTORE_HEALTH_DATA`** — verified: grep of platform `HealthPermissions.java` (API 35) shows zero backup/restore/restore-related constants (85 constants, none match backup|restore|export). **[HIGH]**
- Backup/restore is a **user-facing feature inside Health Connect itself** (Android 14+, shipped around Android 15): Settings → Health Connect → Manage data → Backup and restore → Scheduled export / Import data (export to a chosen storage app, import back). Google support doc. **[HIGH]**
- Implication for myfit: back up **your own app data** (SQLite/Room + your nutrition log) via standard Android auto-backup / D2D transfer and your own export; do not plan on programmatically exporting Health Connect records. **[HIGH]** reasoning from the above.

### A.6 Suggested myfit Health Connect surface (Pixel path)
`connect-client:1.1.0`; read: STEPS, DISTANCE, TOTAL_CALORIES_BURNED, ACTIVE_CALORIES_BURNED, BASAL_METABOLIC_RATE, WEIGHT, BODY_FAT, HYDRATION, NUTRITION; write: HYDRATION, WEIGHT, NUTRITION, and optionally BasalMetabolicRateRecord (BMR you computed). One `aggregate()` call per day bucket (`TimeRangeFilter.between` day boundaries with `ZoneOffset`) is the entire steps/distance/calories read path.

---

## B) Huawei, HarmonyOS 4.3, no GMS, no HMS developer account

### B.0 Platform ground truth
- HarmonyOS 4.3 (EMUI-15-line, AOSP-based) presents itself as Android 12 / API 31 to apps; apps are normal APKs, sideloaded via AppGallery-free install. **[MED]** (Wikipedia version history + community sources; verify `Build.VERSION.SDK_INT` on device)
- **No GMS → no Health Connect.** Health Connect is "exclusive to Android and Google Play" and requires Play services; the HarmonyOS/HMS row in third-party integration matrices says "without GMS — not supported". Huawei Health never writes to Health Connect (no official bridge). **[HIGH]** for "no Health Connect without GMS"; **[HIGH]** for "Huawei Health ≠ Health Connect writer"

### B.1 Reading Huawei Health steps without Health Kit — effectively closed
- **No public, grantable content provider.** Older EMUI had `content://healthmanager/...` / `com.huawei.health` provider URIs, but access is guarded by Huawei permissions (e.g. `com.huawei.health.permission.READ_DATA`) that normal third-party apps cannot obtain; Huawei's own forum states Health Kit "does not support third-party application to retrieve user health data" outside the authorized Health Kit flow. Community bridge apps (Health Sync, Gadgetbridge) confirm there is no first-party open path. **[MED-HIGH]** — expect `SecurityException` if you probe; do a 1-day on-device experiment, but assume closed.
- Huawei Health → Google Fit sharing exists on GMS devices; irrelevant here (no GMS).

### B.2 Huawei Health export (GDPR "Request your data") — works, but manual
- Path: Huawei Health app → Me → Privacy settings → **Request data** (or Huawei ID privacy portal) → choose **Health app** → after hours/days a **ZIP** arrives by email link, **password-encrypted** (you set the password). **[HIGH]** (multiple independent sources: Huawei community threads, github.com/christianeirich/huawei-health-to-health-connect, forums)
- Contents: **JSON files** (per-dataset folders, e.g. daily-steps / `OpenData`-style files), **not CSV** — community tooling converts them; steps and weight are included, exact schema varies by app version and region. **[MED]**
- Verdict: one-time/manual, out-of-app, async. Good for migration/onboarding ("import my history"), useless for daily sync. myfit could offer an in-app **ZIP/JSON importer** for user-dropped files — low effort, real value.

### B.3 Raw `Sensor.TYPE_STEP_COUNTER` — the honest fallback
- Standard Android behavior **[HIGH]** (AOSP Sensor.java + source.android.com sensor-types):
  - Low-power, sensor-hub, **counts only while some client keeps it registered** ("step counter does not count steps if it is not activated"); value = steps since last reboot while activated.
  - Requires `android.permission.ACTIVITY_RECOGNITION` (runtime, API 29+).
  - Pattern: foreground service (Android 14+ `foregroundServiceType="health"`; on API 31 target-31 FGS rules apply) registering `SensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)`, persist last raw value, diff per day, handle reboot (`raw < last`).
- On Huawei specifically: the sensor is still there (Huawei Health itself drives it; Huawei's docs describe their step sensor as hardware counter). Your app's registration counts steps **from the moment it registers** — it will NOT retroactively give you Huawei Health's counter value, and Huawei battery optimization (power-hungry killer on EMUI/HarmonyOS) will happily unregister you. Practical survival needs: auto-start whitelist + "app launch" management in Phone Manager + ignore-battery-optimization. **[MED]** — must be field-tested; classic failure mode is silent sensor gaps after overnight doze.
- Distance/calories from your own steps: estimate client-side (stride × steps; MET-based kcal), since Huawei's calorie math stays locked in Health.

### B.4 Huawei Health Kit (future, needs developer account) — solid when unblocked
- Client path (device-side): Health Service Kit Android SDK, needs **HMS Core (APK)** present (≥ 4.0.2.300; ≥ 5.0.4.300 to read Huawei Health), Huawei Health ≥ 11.x, OAuth consent via Huawei ID, and app registered + **Health Kit service opened** on developer.huawei.com (personal accounts can start; some scopes/real-time APIs need enterprise verification). **[HIGH]** (Huawei getting-started docs)
- Scopes: `Scopes.HEALTHKIT_STEP_READ` / `HEALTHKIT_STEP_WRITE` (`https://www.huawei.com/healthkit/step.read`), plus daily-activity scopes; data types `DT_CONTINUOUS_STEPS_DELTA` (client `readTodaySummation()` / `readDailySummation()`) and cloud-side `com.huawei.continuous.steps.delta`, `com.huawei.daily_activity_summary` (steps, activeCalories, exerciseTime, activeHours). **[HIGH]**
- REST/cloud path: OAuth2 (Huawei ID authorization code → token at `https://oauth-login.cloud.huawei.com/oauth2/v3/token`), POST to Health Kit cloud APIs. Historical data window tied to consent time (week-history scope `historydata.open.week` etc.). **[MED-HIGH]**
- Caveats: approval process takes days–weeks; write-into-Huawei-Health support is limited; recent policy tightened third-party access (e.g., GPS of activities cut off for third parties in 2020). Budget it as phase-2, not launch-blocking.

### B.5 NotificationListener / intent scraping — last resort, fragile
- Huawei Health can emit notifications (goal reached, weekly report), but there is **no per-minute/per-open step ticker notification** to poll reliably; scraping a goal toast once a day gives you one sample, at unknown intraday time. Accessibility-service UI scraping of the Health app works in principle (Tasker/MacroDroid demos exist) but breaks on every Health UI update and needs an egregious permission (accessibility). Huawei Health sends no useful public broadcasts/intents for third parties. **[MED]** — feasible-but-ugly; users see it as malware-grade permissions. Do not ship as primary.

### B.6 Recommended Huawei fallback ladder
1. **Tier 0 — your own sensor counter (ship it):** `TYPE_STEP_COUNTER` foreground service + `ACTIVITY_RECOGNITION` + battery-whitelist onboarding screens. Self-sufficient: steps today/every day going forward, distance & burn computed in-app.
2. **Tier 1 — manual import:** Huawei Health GDPR ZIP/JSON importer (user-triggered) for backfilling history + weight. Also allow manual weigh-in / manual day-entry.
3. **Tier 2 — Health Sync (paid 3rd-party bridge):** on Huawei-without-GMS it can sync Huawei Health → its own store/other clouds, but **not** into Health Connect (no HC without GMS); only worth mentioning to users as data portability, not as an myfit API.
4. **Tier 3 — later, developer account:** Health Kit client SDK with `HEALTHKIT_STEP_READ` (+ daily activity). Clean, official, retroactive history; implement adapter interface now (`StepSource` trait) so HealthKit/HC/Sensor are interchangeable backends.
5. **Tier 4 — notification/accessibility scraping:** only as a per-user DIY opt-in experiment, never default.
- Architecture note: same `StepSource`/`CalorieSource` abstraction on Pixel where Health Connect is Tier 0 and the sensor service is a no-op; on Huawei, sensor is Tier 0 and HC absent.

---

## C) BMR formula — Mifflin-St Jeor as default: yes, defensible
- **Mifflin-St Jeor (1990): ♂ 10W + 6.25H − 5A + 5; ♀ 10W + 6.25H − 5A − 161** (W kg, H cm, A y). The ADA/Academy of Nutrition and Dietetics evidence analysis and Frankenfield et al. systematic review (J Am Diet Assoc 2005, PMID 15883556) found MSJ predicts measured RMR within ±10% more often than Harris-Benedict/Owen/WHO, with narrowest error range → **MSJ is the standard defensible default for general adult populations**. **[HIGH]**
- **Harris-Benedict (1918; revised 1984)**: older cohort, systematically **overestimates** RMR (bias confirmed in Frankenfield 2013, androgen/obesity studies); still listed by ACSM alongside Cunningham as reasonable **for athletes** (with PAL multipliers), and one 2011 MedGem study (PMID 21458373) found HB ≈ MSJ overall in a general sample. Keep HB (revised) as a user-selectable alternative; Cunningham (FFM-based) as an athlete option if body-composition data exists. **[HIGH]**
- Russian-norm context (TDS/ТDS, Нутрициолог, etc.): the regulatory Russian base is **МР 2.3.1.2432-08**, which does not publish its own BMR formula but computes energy needs as **ВОО (BMR) × КФА** (activity coefficients ≈ 1.4 low / 2.0 moderate / 2.5 high, or gradations I–VI); Russian apps therefore plug MSJ/HB into the КФА scheme anyway. So MSJ × КФА (or standard PAL 1.2–1.9) is norm-compatible. **[MED]** — MP doc verified via fcgie.ru PDF; exact per-app formulas of TDS not verified.

---

## Key sources
- Availability: developer.android.com/health-and-fitness/health-connect/availability (Android 9+ w/ Play services; 14+ framework / 13- APK)
- Get started (versions, manifest, permissions, aggregate example): developer.android.com/health-and-fitness/health-connect/get-started
- Releases/stable table: developer.android.com/jetpack/androidx/releases/health-connect (1.1.0 stable 2026-08-26; 1.2.0-alpha06) + maven.google.com metadata (direct fetch)
- Data types (NutritionRecord/HydrationRecord/permissions): developer.android.com/health-and-fitness/health-connect/data-types
- Platform permission constants: android.googlesource.com … android-35/android/health/connect/HealthPermissions.java (fetched, 85 constants, no backup/restore)
- Backup UX: support.google.com/android/answer/15323271 (Settings → Manage data → Backup and restore; Android 14+)
- Steps on-device counting: developer.android.com/health-and-fitness/health-connect/features/steps
- Sensor semantics: android.googlesource.com framework/base Sensor.java TYPE_STEP_COUNTER; source.android.com/docs/core/interaction/sensors/sensor-types
- Huawei gap: fitmesh.fit blog 2026 (no official HC↔Huawei path); mctechsolutions.eu writeup (Health Sync bridge); medium "Health Connect vs Huawei Health Divide"
- Huawei export: github.com/christianeirich/huawei-health-to-health-connect; consumer.huawei.com community threads 51198/137205 (encrypted ZIP, JSON)
- Health Kit: developer.huawei.com Health Service Kit guides (getting-started requirements; HEALTHKIT_STEP_READ scopes page; daily_activity_summary data type; querying daily activities)
- RMR: PubMed 15883556 (systematic review, MSJ best); andéal/AND evidence analysis; PMC10687135 (athletes meta-analysis); МР 2.3.1.2432-08 (fcgie.ru PDF)
