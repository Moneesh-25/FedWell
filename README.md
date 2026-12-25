# FedWell

**Personalized Digital Wellbeing and Behavioural Drift Research**

FedWell is a research-oriented project investigating personalized machine learning for detecting changes in smartphone behavioural patterns, with a focus on data quality, prediction uncertainty, and digital wellbeing.

The project builds on the **FedWell** Android application (package `com.moneesh.digitalwellbeing`), which provides the foundation for collecting daily questionnaire responses and exploring smartphone usage patterns.

> **Status:** Multi-device data collection and centralized ML baseline pipeline verified functionally. Common-APK enrollment, Keystore-backed credential persistence, behavioural feature extraction, session analytics, per-participant Supabase synchronization, dataset validation, EDA, and a centralized `LeaveOneGroupOut` ML baseline pipeline are implemented and functionally verified on 4 test records from 3 participants. Formal metric validation, ethics-approved consent, pilot cohort data collection, personalized learning, uncertainty estimation, behavioural drift detection, and federated learning remain pending.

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
- Enrolled two independent participant identities (one per physical device) using single-use invitation codes.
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

## 4. Machine Learning Research Workspace Overview

The `ml/` directory contains a modular, reproducible Python ML workspace for dataset validation, EDA, centralized baseline training/evaluation, and local experimental inference (see [ml/README.md](ml/README.md) for full architecture, CLI reference, and environment instructions):

- **Core modules (`ml/src/`):**
  - `config.py`: Centralized 11 original features, 7 engineered features, 18 canonical ML inputs, 3 targets, schema bounds, artifact/feature versioning (`1.0.0`), `RANDOM_SEED = 42`, and baseline hyperparameters.
  - `validate_dataset.py`: Schema, duplicate, bound, date, and session-consistency validator for `public.ml_dataset` exports.
  - `feature_engineering.py`: Row-local calculation of the 7 engineered features without cross-row or target/identifier leakage.
  - `preprocessing.py`: Unfitted scikit-learn `CanonicalFeatureValidator`, median `SimpleImputer`, and optional `StandardScaler` factories fitted strictly inside training folds.
  - `model_factory.py`: Fresh `DummyRegressor`, scaling `Ridge`, and non-scaling `RandomForestRegressor` baseline factories.
  - `evaluate.py`: Participant-grouped `LeaveOneGroupOut` cross-validation with per-fold cloning, overlap assertions, and aligned MAE/RMSE evaluation.
  - `train.py`: End-to-end training CLI producing aggregate metrics and sanitized `.joblib` artifacts (`--input`, `--output-dir`, `--models`, `--overwrite`).
  - `predict.py`: Local experimental non-clinical inference CLI (`--model`, `--input`, `--output`) validating artifact schema/versions, preserving raw unclipped scores, and flagging values outside `[1, 5]`.
- **Automated tests (`ml/tests/`):** 48 `pytest` tests across 7 test files (45 synthetic/portable unit tests runnable without private datasets, plus 3 optional local-dataset equivalence checks that skip gracefully when no export is present).
- **Integrated notebooks (`ml/notebooks/`):** `01_exploratory_data_analysis.ipynb` and `02_baseline_models.ipynb` import directly from `ml/src/` to avoid duplicated logic, preserve research visualizations and pseudonymized participant summaries, and default to isolated temporary artifact execution so existing saved models and results are not overwritten.

> **Preliminary Verification Scope:** Functional pipeline execution was verified in Ubuntu WSL 2 (`Python 3.14.4`, `scikit-learn 1.10.0`) on 4 test records from 3 participants (`DummyRegressor` mean MAE `0.7222` / RMSE `0.8901`, `RandomForestRegressor` mean MAE `0.7733` / RMSE `0.8859`, `Ridge` mean MAE `1.1975` / RMSE `1.6562`). This 4-record dataset is suitable **only for functional testing**, not scientific performance conclusions or clinical use.

## 5. Technology Stack

| Component | Technology | Status |
|---|---|---|
| Android application | Kotlin, Jetpack Compose | Implemented prototype |
| Behavioural & session analytics | Android UsageStatsManager (`UsageEvents`) | Implemented; validation pending |
| Backend | Supabase Edge Functions, PostgreSQL | Registration and upload verified |
| Machine learning | Python, scikit-learn (Ubuntu WSL 2 / Windows) | Centralized baseline pipeline verified (4 test records); scientific evaluation pending |
| Federated learning | To be evaluated | Planned (not implemented) |
| Version control | Git, GitHub | In use |

## 6. Development Roadmap

- [x] Establish the Android application foundation.
- [x] Create the GitHub repository and initial project documentation.
- [x] Implement multi-participant registration and verify multi-device backend uploads.
- [x] Implement dataset validation, EDA, and centralized baseline ML pipeline (functional verification on 4 test records).
- [ ] Implement automatic background synchronization and data export.
- [ ] Establish formal faculty-approved participant consent, privacy safeguards, and research ethics.
- [ ] Validate behavioural and session metric accuracy and conduct a pilot study.
- [ ] Evaluate baseline ML models on sufficient pilot cohort data.
- [ ] Evaluate personalization, behavioural drift detection, and uncertainty estimation.
- [ ] Investigate federated learning experiments.

## 7. Privacy and Ethics

Digital wellbeing data may be sensitive. Any participant study must follow informed consent, data minimization, secure storage, and applicable institutional ethics requirements.

Participant records, device tokens, API secrets, and service-role keys must not be committed to the repository.

## 8. Limitations and Pending Work

FedWell is a research project, not a clinical diagnostic system. Its outputs must not be interpreted as medical diagnoses. Research claims will depend on empirical evaluation and appropriate validation.

The current prototype uploads usage metrics and questionnaire responses to a centralized Supabase database and evaluates centralized ML baselines on 4 test records for pipeline verification only. Personalized learning, uncertainty estimation, behavioural drift detection, differential privacy, federated learning, and fully anonymous data collection are **not** implemented yet.

The following components remain pending and are not yet implemented:

- Automatic background synchronization (currently triggered on daily check-in completion and manual retry).
- Formal faculty- and ethics-approved informed consent text with consent version tracking.
- Formal behavioural and session metric accuracy validation across devices and larger participant cohorts.
- API rate limiting and abuse protection on backend endpoints.
- Administrator-controlled participant credential recovery (for lost devices, app reinstalls, or ambiguous registration failures).
- Isolated database restoration testing of the reconstructed reference schema snapshot (`supabase/schema/20261214000000_fedwell_baseline.sql`) in a clean environment.
- Scientific evaluation of baseline ML models on a sufficiently large pilot dataset, followed by personalized learning, behavioural drift detection, uncertainty estimation, and federated learning experiments.

## License

No open-source license has been selected yet.
