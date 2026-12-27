# SpinShot

Nagrywasz obiekt, obchodząc go z telefonem, a potem przewijasz klatki palcem.
Działa w pełni offline (brak uprawnienia INTERNET). Android 8.0+ (API 26).

## Suwaki

| Poziom | Jakość: klatka / JPEG / MP4 (bit/piksel) | Płynność: co ile / film / maks. klatek |
|---|---|---|
| 1 | 540×720 / 75 / 0,20 | 4° lub 300 ms / 15 kl./s / 100 |
| 2 | 720×960 / 82 / 0,25 | 3° lub 250 ms / 18 kl./s / 130 |
| 3 (domyślny) | 960×1280 / 88 / 0,30 | 2,5° lub 200 ms / 20 kl./s / 160 |
| 4 | 1080×1440 / 92 / 0,35 | 2° lub 150 ms / 22 kl./s / 200 |
| 5 | 1200×1600 / 95 / 0,40 | 1,5° lub 100 ms / 24 kl./s / 250 |

Rozmiar to górny limit: mniejszy obraz z aparatu nie jest powiększany. Ustawienia z chwili
nagrania są zapisane w manifeście i decydują o eksporcie.

## Eksport MP4

W przeglądarce nagrania: **Zapisz film w galerii** → `Movies/SpinShot/`. H.264 bez dźwięku,
pętla tam i z powrotem, co najmniej ok. 6 s, bitrate 3–30 Mbit/s (w granicach enkodera).
Z bardzo długich serii klatki są wybierane równomiernie (90–200). Limit czasu: 3 minuty.
Android 8–9 poprosi o dostęp do pamięci. Nie zamykaj aplikacji w trakcie eksportu.

## APK z GitHub Actions

1. Wrzuć zawartość tego folderu do repozytorium na GitHubie (razem z ukrytym `.github/`).
   ```
   git init && git add . && git update-index --chmod=+x gradlew
   git commit -m "SpinShot" && git branch -M main
   git remote add origin <adres repozytorium> && git push -u origin main
   ```
2. Zakładka **Actions** → ostatni przebieg → artefakt **spinshot-debug-apk**.
3. Rozpakuj i zainstaluj `app-debug.apk` (zezwól na instalację z nieznanych źródeł).

Każdy przebieg CI podpisuje APK nowym kluczem debug, więc przed instalacją nowszego
buildu może być trzeba odinstalować poprzedni (to usuwa nagrania).

## Budowanie lokalne

JDK 17 i Android SDK 36 (Android Studio wystarczy): `./gradlew testDebugUnitTest assembleDebug`

## Jak działa

- **Nagrywanie:** klatka co kilka stopni obrotu (game rotation vector), do naciśnięcia Stop.
  Cofanie i drżenie ręki nie dodają klatek, a samo przesuwanie telefonu w bok ich nie dodaje.
  Cichy bezpiecznik: limit klatek (100–250) i 2 minuty.
- **Brak żyroskopu:** klatka co 100–300 ms (włącza się sam, gdy nie ma czujnika).
  Przesunięcie suwaka płynności ustawia pasujący odstęp; można go potem zmienić.
- **Kadr:** podgląd i zapisane klatki mają wspólny wycinek 3:4.
- **Siatka 3×3** jest tylko na podglądzie, nie trafia do zdjęć ani filmu.
- **Zapis:** `filesDir/captures/<id>/frame_NNNN.jpg` + `manifest.json`.
  Przerwane nagrania (`*.tmp`) są usuwane przy starcie.
- **Ustawienia** są zapamiętywane.
- **Przeglądanie:** przeciągnięcie przez całą szerokość = cała sekwencja, z bezwładnością.
  „Odwróć kierunek” zmienia stronę przewijania (np. dla panoramy robionej w miejscu).

```json
{ "version": 1, "id": "...", "createdAtMillis": 0, "mode": "rotation",
  "width": 960, "height": 1280, "sweepDegrees": 92.5, "quality": 2, "smoothness": 2,
  "frames": [ { "file": "frame_0000.jpg", "timeMs": 0, "yawDeg": 0.0 } ] }
```

Poziomy jakości są w `core/CaptureSettings.kt`.

## Do sprawdzenia na telefonie

Nagranie w obie strony, przewijanie zgodne z ruchem palca, przejście do tła w trakcie
nagrywania, odmowa uprawnienia do aparatu, usuwanie z galerii, eksport na każdym końcu
suwaków (kolory i proporcje filmu), brak skoku kadru po „Nagrywaj”, widoczność filmu w galerii telefonu.
