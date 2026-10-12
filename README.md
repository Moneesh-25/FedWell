FedWell: Personalized Digital Wellbeing Research

FedWell is a research-oriented project exploring personalized and uncertainty-aware behavioural drift detection for digital wellbeing using smartphone behavioural data.

The project builds on an Android application called DigitalWellbeing, which provides the foundation for collecting daily wellbeing-related inputs and exploring smartphone usage patterns.

Project Vision

Digital behaviour can change over time due to changing routines, workload, stress, and other contextual factors. FedWell aims to investigate whether personalized machine learning models can identify meaningful changes in an individual's behavioural patterns while accounting for missing data and prediction uncertainty.

Current Implementation

The Android application currently provides:

A dashboard for digital wellbeing.

Screen-time usage data retrieval using Android usage statistics.

A daily questionnaire with locally stored responses.

A user interface for viewing wellbeing-related information.

An Android application structure built with Kotlin and Jetpack Compose.

Note: Screen-time measurements and other collected signals require further validation before they are used in research experiments.

Planned Research Components

The following components are planned and are not yet claimed as implemented:

Personalized behavioural drift detection.

Data-quality and missing-data awareness.

Uncertainty estimation and cautious prediction when confidence is low.

Comparisons between population-level and personalized models.

Evaluation of federated learning approaches.

Research evaluation using appropriate participant-aware validation.

Technology Stack

Android: Kotlin, Jetpack Compose

Platform APIs: Android UsageStatsManager

Backend (integration in progress): Supabase Edge Functions and PostgreSQL

Planned machine learning: Python and scikit-learn

Planned research direction: Federated learning and uncertainty-aware prediction

Version control: Git and GitHub

Development Roadmap

Complete and validate Android data collection.

Integrate reliable backend uploads and data export.

Establish participant consent, privacy safeguards, and an appropriate research protocol.

Conduct a pilot study and assess data quality.

Develop and evaluate baseline machine learning models.

Investigate personalization, uncertainty estimation, and federated learning.

Document experimental results and limitations.

Privacy and Ethics

Digital wellbeing data can be sensitive. Data collection and research participation should follow informed-consent requirements, data minimization, secure storage, and applicable institutional ethics procedures.

Do not commit participant records, device tokens, API secrets, service-role keys, or other confidential information to this repository.

Project Status

Early development — Android foundation implemented; backend integration and research ML components are in progress.

Disclaimer

FedWell is a research project, not a clinical diagnostic system. Predictions or insights must not be interpreted as medical diagnoses.

License

No open-source license has been selected yet. All rights remain with the respective copyright holder unless a license is added.