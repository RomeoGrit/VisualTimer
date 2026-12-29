# Visual Timer su „tikslus laikas iki“ — TODO

Paketas: `at.cwiesner.android.visualtimer` (originalas) → nauja atskira programa, švari (clean-room) implementacija pagal stebimą elgseną. Reklamų, analitikos ir pirkimų — nėra.

## Priimti sprendimai (2026-12-29)

- [x] Įvedus tik laiką, kuris šiandien jau praėjo → **klausti kiekvieną kartą**: „Rytoj tuo pačiu laiku“ / „Pasirinkti datą“ / „Atšaukti“.
- [x] v1 palaiko **kelis vienalaikius laikmačius** (sąrašas).
- [x] Pabaiga turi veikti ir uždarius programą / užrakinus telefoną: **exact alarm + garsas/vibracija + pranešimas**.
- [x] **Jokių reklamų** ir nereikalingų SDK.

## 1. Originalo išardymas (pavyzdys)

- [ ] Paleisti `christoph-wiesner-visual-timer.apk` (24 MB) įrenginyje/emuliatoriuje, pereiti visus ekranus, fiksuoti screenshotais: trukmės įvedimas, disko/system vizualas, pause/resume/cancel, pabaigos garsas, nustatymai.
- [x] APK metaduomenys: 4 dex, Compose + Hilt, ad SDK (AppLovin/Unity/Mintegral `assets/ad-viewer`, `assets/template`), keli ABI (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`). Manifest + leidimai. **Nekopijuojam** kodo/assetų — tik elgsenos ir UX principai.
- [ ] Fiksuoti originalo vizualinio disko logiką: dalis lieka proporcinga likusiai trukmei, centre — likęs laikas.

## 2. Naujo projekto karkasas

- [x] Naujas katalogas (pvz. `VisualTimer/`), Kotlin + Jetpack Compose (Material 3) — kaip originale, bet be Hilt/ads. Paprastas ViewModel + `StateFlow`.
- [x] `minSdk 26`, `targetSdk` naujausias; paketo pavadinimas naujas (ne `at.cwiesner.*`).
- [ ] Lygiavertes priklausomybės: `datastore-preferences` (saugojimas), `work-runtime` nereikia.
- [x] Programos ikona ir pavadinimas (darbinis: „Visual Timer LT“ / „Laikmatis“).

## 3. Laiko skaičiavimas (širdis)

Visi laikmačiai saugomi kaip **absoliutus pabaigos laikas** (`endEpochMillis`, tiksliai iki sekundžių/ms). Likęs laikas visada skaičiuojamas iš `end - now` kiekvieną tick'ą — jokių rankinių atimčių ir jokio „kol skaičiavau, minutė pasisuko“ problemos.

- [x] **Režimas „Trukmė“**: įvedimas dienomis, valandomis, minutėmis, sekundėmis (pvz. `7 d 1 h 0 min 0 s`), stepperiai + skaitiniai laukai; paleidimo momentu apskaičiuojamas tikslas.
- [x] **Režimas „Iki laiko“**: datos + laiko pasirinkimas:
  - greiti pasirinkimai: **Šiandien / Rytoj / +2 dienos / +3 dienos …** ;
  - Material date picker (kalendorius) + time picker su sekundėmis;
  - tik-šio-laiko įvedimas (pvz. `15:23`) pagal nutylėjimą = šiandien, nebent praėjo (žr. sprendimą aukščiau).
- [x] Praėjusio laiko dialogas: „Rytoj tuo pačiu laiku“ / „Pasirinkti datą ranka“ / „Atšaukti“.
- [x] Prieš paleidimą gyva peržiūra: „Tikslas: šiandien 15:23:00 — liko 5 v 8 min 12 s“.
- [x] Pasirinktinė etiketė (pvz. „Traukinys“) — kad kelių laikmačių sąraše aišku, kas kas.
- [x] DST ir ribos: `Europe/Vilnius` pavasario/rudens perėjimai, mėnesio/meto ribos (data+laikas per `java.time.LocalDateTime.atZone(ZoneId.systemDefault())`).

## 4. Ekranai ir vizualas

- [x] **Sąrašo ekranas**: aktyvūs laikmačiai (mini diskelis / likęs laikas, tikslas data+laikas, etiketė); tuščia būsena; naujo laikmačio kūrimas (FAB/mygtukas).
- [x] **Pilnas vizualinis laikmatis** (paspaudus elementą): mažėjantis diskas proporcingai likusiai daliai, centre didelis likęs laikas `d h min s`, po juo tikslas (pvz. „15:23 šiandien“ / „po 2 d. 3 v.“).
- [x] Ilgiems laikmačiams (dienos): diskas beveik nejuda — kompensuoti aiškiu skaitiniu rodmeniu; svarstyti papildomą „dienos/valandos“ žiedą (tik jei paprasta).
- [x] Veiksmai: **Pauzė/Tęsti** (pauzė pastumia tikslą), **Atšaukti**, galbūt „+5 min“ pratęsimas.
- [x] Tamsus/šviesus režimas pagal sistemą; `KEEP_SCREEN_ON` pilname laikmatyje (nebūtinai sąraše).

## 5. Fonas, pabaiga, patikimumas

- [x] Kiekvienam laikmačiui `AlarmManager.setExactAndAllowWhileIdle()` su unikaliu `PendingIntent` (uždarę programą — vis tiek suveiks).
- [x] Leidimai / UX: `SCHEDULE_EXACT_ALARM` (arba `USE_EXACT_ALARM`) Android 12+, `POST_NOTIFICATIONS` Android 13+; jei tikslus žadintuvas neleidžiamas — nukristi į `setAndAllowWhileIdle` ir aiškiai perspėti vartotoją + mygtukas į nustatymus.
- [x] Paleidimo metu: `BootReceiver` (po perkrovimo perplanuoti visus ateities laikmačius), žadintuvų atkūrimas po programos atnaujinimo.
- [x] Pabaigos `BroadcastReceiver` → pranešimas (su veiksmu „Atidaryti“), garsas (alarm/notification ringtone, kartojasi iki paspaudimo), vibracija.
- [x] Pranešimai kiekvienam laikmačiui atskiri (veiksmai: sustabdyti garsą, atidaryti programą, galbūt „Atidėti 5 min“).
- [ ] OEM baterijos optimizacijos rizikos pastaba (kai kuriems gamintojams reikia išimties — rodyti subtilų priminimą nustatymuose, jei laiku nepateko).

## 6. Saugojimas ir būsena

- [x] DataStore: laikmačių sąrašas (`id`, `endEpochMillis`, `totalDurationMillis`, `label`, `pausedRemainingMillis?`, `createdAt`).
- [x] Programa atgaivina būseną po „kill“, rotacijos ir perkrovimo; pasibaigę — pašalinami arba pažymimi ir siūlomi uždaryt.

## 7. Testai ir verifikacija

- [x] Unit testai: šiandien ateityje, šiandien praeityje (dialogo sąlyga), rytoj, `+2 dienos`, `7 d 1 h`, mėnesio/metų ribos, DST (`2026-03-29`, `2026-10-25` Europe/Vilnius), tikslas = „dabar“ riba paleidimo momentu.
- [ ] Rankinis įrenginio testas: nustatyti tikslą už ~1 min, užrakinti telefoną, uždaryti programą → suveikia garsas + pranešimas; patikrinti po perkrovimo, jei įmanoma.
- [x] `assembleDebug`, įdiegti APK, peržvalga emuliatoriuje/įrenginyje pagal 4 skyriaus ekranus.

## 8. Atidaryti klausimai (neblokuoja v1)

- [x] Pabaigos garsas: loop iki paspaudimo ar vienkartinis? „Atidėti“ (snooze) — daryti?
- [ ] Ar reikia kelių skirtingų spalvų/temų diskui, kaip originale?
- [ ] Istorija / „paskutiniai laikmačiai“ sąrašas — ar verta v1?

## Įgyvendinimo pastabos (2026-12-29)

- Saugojimui panaudotas `SharedPreferences` + JSON vietoj DataStore (mažiau priklausomybių, ta pati elgsena).
- Patikrinta įrenginyje: tikslus žadintuvas suveikė programai esant fone/Home ekrane — `AlertService` paleido loop garsą + vibraciją ir foreground pranešimą su „Sustabdyti“ veiksmu.
- Netestuoti: perkrovimas (`BootReceiver` kodas yra), OEM baterijos optimizacijos elgsena.

## 9. Audito rastos klaidos (2026-12-30)

- [x] Auditas dėl kenkėjiško kodo ir logikos klaidų: kenkėjiško kodo nerasta; rastos logikos klaidos – žemiau.
- [x] `AlertService.kt` (eil. 62–89, `startSoundAndVibration`): prieš kurdamas naują `MediaPlayer` / `Vibrator` išleisti ankstesnius (`stop()` + `release()`); dabar po kelių `onStartCommand` iš eilės (pvz., `BootReceiver` ciklas per kelis pasibaigusius laikmačius ar du laikmačiai tame pačiame momente) senesni grotuvai lieka be nuorodos ir signalas groja iki proceso mirties net paspaudus „Sustabdyti“. Patikrinti įrenginyje: po perkrovimo su 2 pasibaigusiais laikmačiais vienas „Sustabdyti“ nutildo garsą. (Kodas sutaisytas; dvigubo starto įrenginio testas per shell neįmanomas — receiveris neeksportuojamas — paliktas rankiniam perkrovimo testui.)
- [x] `TimerModel.kt` (eil. 51–67, `TimeCalc.formatRemaining`): rodyti iki 3 reikšmingiausių **net nulinių** vienetų, praleidžiant nulinius (kaip nurodyta komentare). Dabar, kai tarp nulinių vienetų yra nulis, nuliniai rodomi, o mažiausiai reikšmingas net nulinis pradingsta: `1 d. 2 val. 0 min. 5 sek.` rodoma kaip „1 d. 2 val. 0 min.“, `1 d. 0 val. 30 min.` – kaip „1 d. 0 val. 30 min.“. Atnaujinti `TimeCalcTest` (pridėti abu atvejus).
- [x] `MainActivity.kt` (eil. 368, `TimerListScreen`): pristabdytam laikmačiui vietoj pasenusio „Iki <endAtMillis>“ rodyti „Pristabdyta“ (kaip `TimerWidget.kt` eil. 59) – po pauzės `endAtMillis` nebeaktualus, bet vis tiek rodomas „vakar/šiandien HH:mm:ss“.
- [x] `ActiveTimerService.kt` (eil. 61–65): kai `nextTimer() == null`, tarnyba grįžta be `startForeground()`; jei tokia tarnyba būtų paleista per `startForegroundService()`, sistema mestų `Context.startForegroundService() did not then call Service.startForeground()`. Šiuo metu `TimerNotifier.refresh()` tai apsaugo (paleidžia tik esant laikmačiui), todėl užduotis latentinė, prioritetas žemas: prieš `stopSelf()` iškviesti `startForeground()` su minimalia pranešimu.

## Sėkmės kriterijus

10:14 įvedus tikslą „15:23 šiandien“ ir paspaudus „Paleisti“ 10:15:40, pabaiga įvyksta tiksliai 15:23:00 — be rankinio skaičiavimo ir be minutės slinkimo klaidos; veikia ir su užrakintu ekranu bei uždaryta programa.
