# FedWell

**Personalized Digital Wellbeing and Behavioural Drift Research**

FedWell is a research-oriented project investigating personalized machine learning for detecting changes in smartphone behavioural patterns, with a focus on data quality, prediction uncertainty, and digital wellbeing.

The project builds on the **FedWell** Android application (package `com.moneesh.digitalwellbeing`), which provides the foundation for collecting daily questionnaire responses and exploring smartphone usage patterns.

> **Status:** Multi-device registration and synchronization prototype verified. Common-APK enrollment, Keystore-backed credential persistence, behavioural feature extraction, session analytics, and per-participant Supabase synchronization are implemented and tested on physical devices; automatic sync, formal metric validation, ethics-approved consent, and research ML/federated learning components remain pending.

---

## 1. Research Overview

Digital behaviour can vary across individuals and change over time. FedWell aims to investigate whether personalized models can identify meaningful behavioural changes while accounting for incomplete data and uncertainty in model predictions.

### Research objectives

- Investigate personalized behavioural drift detection.
- Evaluate the effect of missing and low-quality data.
- Explore uncertainty-aware predictions and cautious abstention.
- Compare population-level and personalized models.
- Investigate federated learning as a privacy-conscious training approach.

These are proposed research directions and will be evaluated experimentally.

## 2. Android Application

The current application is built with Kotlin and Jetpack Compose.

### Implemented foundation

- FedWell application branding, launcher icon, splash screen, updated colour palette, and Home/Insights navigation.
- Multi-participant onboarding (`RegistrationScreen`, `RegistrationManager`) allowing a common APK to enroll independent devices via single-use, expiring 64-character hexadecimal invitation codes.
- Hardware-backed local credential storage (`SecureCredentialStorage`) using Android Keystore AES-256-GCM encryption with unique randomized IVs, excluded from Android cloud backup and device transfer (`backup_rules.xml`, `data_extraction_rules.xml`).
- Event-based daily screen-time extraction and application name resolution using Android `UsageStatsManager` (`UsageEvents`), filtering system overlays and duplicate events.
- Behavioural feature extraction covering phone unlocks, app openings, app switches, and unique applications used.
- Session analytics covering total usage sessions, average and longest session duration, short session count, average session gap, and night-time usage duration displayed on the Insights screen.
- Nine-item daily questionnaire (Habitual Checking, Perceived Overuse, and State FoMO) with participant-scoped local storage and per-participant Supabase daily record synchronization.

Screen-time, behavioural, and session metrics are implemented for prototype exploration and require formal accuracy validation before use in research experiments.

### Participant Registration and Data Architecture

In the current prototype, data collection follows a centralized client-server architecture:

1. **Common APK Enrollment**: The APK contains no embedded participant device tokens. Unregistered devices launch into `RegistrationScreen`, where the participant reviews provisional study information, acknowledges consent, and submits a 64-character hexadecimal invitation code.
2. **Registration API (`register-participant`)**: Validates and redeems the single-use invitation code atomically in PostgreSQL (`register_participant`), returning a participant UUID, participant code, and participant-specific device token. JWT verification is disabled on this endpoint because authentication uses single-use invitation codes.
3. **Secure Credential Storage**: Returned credentials are encrypted with an Android Keystore AES-256-GCM key and stored locally in `fedwell_secure_credentials.xml` (excluded from backups and device transfers). Registered devices bypass onboarding on subsequent launches.
4. **Upload API (`upload-records`)**: Authenticated via the per-participant `x-device-token` header retrieved from `SecureCredentialStorage`. Uploads daily screen-time, app usage, behavioural/session metrics, and questionnaire scores to `public.daily_records` using `(participant_id, local_date)` upserts.

### Verified Multi-Device Testing Milestone (2026-12-11)

Physical-device verification of multi-participant enrollment and synchronization has been completed:

- Installed the same common debug APK on both a Google Pixel 10a and a Vivo Android device.
- Enrolled two independent participant identities (`FW-TEST-002` and `FW-TEST-003`) using single-use invitation codes.
- Confirmed both devices uploaded same-day (`2026-12-11`) records to Supabase without participant record collisions, including all 11 numerical behavioural features and three questionnaire dimension scores.
- Verified Keystore-backed credential persistence on Pixel 10a across an application force-stop without re-prompting registration.

### Building and Testing

Build the debug APK locally using the Gradle wrapper (low-memory JVM flags shown for resource-constrained Windows environments):

```powershell
.\gradlew.bat assembleDebug --no-daemon "-Dorg.gradle.jvmargs=-Xmx768m -XX:MaxMetaspaceSize=384m -XX:+UseSerialGC -Dfile.encoding=UTF-8"
```

Run local JVM unit tests:

```powershell
.\gradlew.bat testDebugUnitTest --no-daemon "-Dorg.gradle.jvmargs=-Xmx768m -XX:MaxMetaspaceSize=384m -XX:+UseSerialGC -Dfile.encoding=UTF-8"
```

Install on a connected Android test device:

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 3. Supabase Backend Directory Overview

The `supabase/` directory stores a reference schema snapshot and Edge Function backup for reproducibility (see [supabase/README.md](supabase/README.md) for full details):

- `supabase/config.toml`: Edge Function gateway settings (`verify_jwt = false` for custom invitation and device-token authentication).
- `supabase/functions/register-participant/index.ts`: Single-use invitation redemption and device-token issuance Edge Function.
- `supabase/functions/upload-records/`: Authenticated daily record ingestion Edge Function (`index.ts`, `deno.json`).
- `supabase/schema/20261214000000_fedwell_baseline.sql`: Manually reconstructed reference schema snapshot (`participants`, `participant_invites`, `daily_records`, `register_participant` RPC, RLS, and role grants) based on production metadata retrieved on 14 December 2026. Kept under `supabase/schema/` (not `supabase/migrations/`) so it is not treated as an executable production migration. Automatic production deployment is currently disabled in Supabase, future incremental migrations must be reviewed and reconciled with the existing database before deployment, and isolated restoration testing into a clean environment remains pending.

## 4. Technology Stack

| Component | Technology | Status |
|---|---|---|
| Android application | Kotlin, Jetpack Compose | Implemented prototype |
| Behavioural & session analytics | Android UsageStatsManager (`UsageEvents`) | Implemented; validation pending |
| Backend | Supabase Edge Functions, PostgreSQL | Registration and upload verified |
| Machine learning | Python, scikit-learn | Planned |
| Federated learning | To be evaluated | Planned |
| Version control | Git, GitHub | In use |

## 5. Development Roadmap

- [x] Establish the Android application foundation.
- [x] Create the GitHub repository and initial project documentation.
- [x] Implement multi-participant registration and verify multi-device backend uploads.
- [ ] Implement automatic background synchronization and data export.
- [ ] Establish formal faculty-approved participant consent, privacy safeguards, and research ethics.
- [ ] Validate behavioural and session metric accuracy and conduct a pilot study.
- [ ] Establish baseline machine learning models.
- [ ] Evaluate personalization and uncertainty estimation.
- [ ] Investigate federated learning experiments.

## 6. Privacy and Ethics

Digital wellbeing data may be sensitive. Any participant study must follow informed consent, data minimization, secure storage, and applicable institutional ethics requirements.

Participant records, device tokens, API secrets, and service-role keys must not be committed to the repository.

## 7. Limitations and Pending Work

FedWell is a research project, not a clinical diagnostic system. Its outputs must not be interpreted as medical diagnoses. Research claims will depend on empirical evaluation and appropriate validation.

The current prototype uploads usage metrics and questionnaire responses to a centralized Supabase database and does **not** yet implement federated learning, differential privacy, or fully anonymous data collection.

The following components remain pending and are not yet implemented:

- Automatic background synchronization (currently triggered on daily check-in completion and manual retry).
- Formal faculty- and ethics-approved informed consent text with consent version tracking.
- Formal behavioural and session metric accuracy validation across devices and larger participant cohorts.
- API rate limiting and abuse protection on backend endpoints.
- Administrator-controlled participant credential recovery (for lost devices, app reinstalls, or ambiguous registration failures).
- Isolated database restoration testing of the reconstructed reference schema snapshot (`supabase/schema/20261214000000_fedwell_baseline.sql`) in a clean environment.
- Baseline machine learning models, personalized behavioural drift detection, uncertainty estimation, and federated learning experiments.

## License

No open-source license has been selected yet.
