# Laikmatis (VisualTimer)

Android programa su vizualiu apskritimo formos laikmačiu, skirta greitai nustatyti tiek trukmę, tiek tikslią pabaigos datą ir laiką — pavyzdžiui, traukinio atvykimą.

![Laikmačių sąrašas](docs/screenshots/timers-v2.png)
![Vizualus laikmatis](docs/screenshots/detail.png)
![Naujas laikmatis](docs/screenshots/create.png)

## Funkcijos

- **Du laikmačio nustatymo būdai**
  - **Trukmė** — dienos, valandos, minutės ir sekundės.
  - **Iki laiko** — tikslus pasiekimo laikas. Galima rinktis „Šiandien“, „Rytoj“, „+2 d.“, „+3 d.“, „+7 d.“ arba datą kalendoriuje.
  - Jei šiandienos laikas jau praėjo, programa paklaus, ar skaičiuoti iki to paties laiko rytoj, pasirinkti datą ar atšaukti.
- **Greitasis skaitmenų įvedimas** — mikrobangės krosnelės principu:
  - `3` → 3 sekundės;
  - `300` → 3 minutės;
  - `1504` → 15 min. 4 sek.;
  - `3001500` → 3 d. 15 min.;
  - tikslui `001350` → 00:13:50.
- **Sinchronizuotas įvedimas** — skaitmenys ir atskiri laukeliai atvaizduoja tą pačią reikšmę; perjungus režimą reikšmės išlieka.
- **Keli laikmačiai vienu metu** — sąrašas su likusiu laiku, tikslu ir miniatiūriniu apskritimu.
- **Vizualus pyragas** — raudona apskritimo dalis tirpsta laikrodžio rodyklės kryptimi proporcingai likusiai trukmei.
- **Paskutinė minutė su milisekundėmis** — likę mažiau nei 60 sekundžių, laikas rodomas formatu `42,317 sek.` ir atnaujinamas sklandžiai.
- **Redagavimas** — galima pakeisti pavadinimą, likusią trukmę arba tikslą. Keičiant tik pavadinimą, absoliutus pabaigos laikas nesikeičia.
- **Pauzė, tęsimas, +5 min. ir atšaukimas**.
- **Signalas uždarius programą** — tikslus žadintuvas, garsas, vibracija ir pranešimas veikia, kai programa uždaryta arba ekranas užrakintas.
- **Aktyvaus laikmačio pranešimas** — nuolatinis pranešimas su likusiu laiku, progresu ir veiksmais „Pauzė“ / „Atšaukti“.
- **Home ekrano widget'as** — rodo artimiausią skambėjimą, likusį laiką ir tikslą.
- **Tamsios ir šviesios temos** pagal sistemos nustatymus.
- Be reklamų ir papildomų analitikos SDK.

## Kaip nustatyti laikmatį iki konkretaus laiko?

1. Paspauskite **„Sukurti laikmatį“** ar mygtuką **„Naujas“**.
2. Pasirinkite **„Iki laiko“**.
3. Nustatykite dieną ir laiką, pavyzdžiui, `15:23:00`.
4. Paspauskite **„Paleisti laikmatį“**.

Jei dabar 10:15:40, o tikslas 15:23:00, programa pati apskaičiuos likusių 5 val. 7 min. 20 sek. trukmę. Tikslas saugomas kaip absoliutus laikas, todėl vėlesni skaičiavimai neslenka.

## Widget'o pridėjimas

1. Ilgai palaikykite tuščią vietą Home ekrane.
2. Pasirinkite **„Valdikliai“**.
3. Raskite **„Laikmatis“** ir vilkite jį į ekraną.

Kai laikmačių keli, pranešime ir widget'e rodoma artimiausiai skambėsiantis laikmatis.

## Leidimai

Kad signalas laiku suveiktų uždarius programą, gali reikėti šių leidimų:

- **Pranešimai** — pabaigos signalui ir aktyvaus laikmačio pranešimui;
- **Tikslūs žadintuvai** — kad pabaigos signalas nenumigtų „Doze“ režimu;
- **Vibracija** — pabaigos vibracijai.

Jei tikslių žadintuvų leidimas neįjungtas, programa parodys mygtuką, vedantį į sistemos nustatymus.

## Suderinamumas

- Minimali Android versija: **Android 8.0 (API 26)**
- Programuota su Kotlin ir Jetpack Compose.

## Kūrimas iš kodo

Reikalinga JDK 17 ir Android SDK. Projekte naudojama `compileSdk 34`.

Jei `local.properties` failo nėra, sukurkite jį ir nurodykite savo Android SDK kelią, pavyzdžiui:

```properties
sdk.dir=C:\\path\\to\\android-sdk
```

Windows sistemoje:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

Sugeneruotas APK bus čia:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Projekto struktūra

- `app/src/main/java/lt/romeo/visualtimer/MainActivity.kt` — pagrindiniai ekranai ir UI
- `TimerModel.kt` — laikmačio modelis ir laiko skaičiavimai
- `AlarmScheduler.kt`, `Receivers.kt` — tikslūs žadintuvai ir paleidimas po perkrovimo
- `AlertService.kt` — pabaigos garsas ir vibracija
- `ActiveTimerService.kt` — nuolatinis aktyvaus laikmačio pranešimas
- `TimerWidget.kt` — Home ekrano widget'as
- `TimerStore.kt` — laikmačių saugojimas įrenginyje

## Pastaba

Tai asmeniniam naudojimui sukurta programa, išaugusi iš poreikio patogiai nustatyti laikmatį iki konkretaus atvykimo laiko, o ne skaičiuoti skirtumą ranka.
