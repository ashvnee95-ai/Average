# Average

Android app for cricket head-to-head score averages from uploaded screenshots.

## MVP features
- Select multiple match screenshots from the phone.
- On-device ML Kit text recognition.
- Review/edit OCR text before saving.
- Store match records locally.
- Select two teams from dropdowns; calculate separate average runs and wickets using only matches where those two teams played each other.
- Add more screenshots later; saved records remain.

OCR parsing is an initial MVP and should be checked against your actual Cricket 24 screenshots before relying on the statistics.

## Build
Open in Android Studio or use the included GitHub Actions workflow to build a debug APK.
