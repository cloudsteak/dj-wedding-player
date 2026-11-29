# Google Play előkészítés — WeddingCue

Ezt a fájlt a közzététel után töröljük. Nem felhasználói dokumentáció, és nem kell a végleges áruházi anyag része legyen.

A közzétevő neve az áruházban: **CloudMentor**. Az alkalmazás neve: **WeddingCue**. A csomag neve: `app.weddingcue`. A csomag neve az első feltöltés után nem változtatható.

Ma (2026. november 29.) a Play az új alkalmazástól Android 16-ot, vagyis API 36-ot kér. A projekt még API 35-re készül. Ezt a fájlt követve a fiók, a kulcs, a szöveg és az adatlap előkészíthető. Az első elfogadott feltöltés előtt a cél API-t 36-ra kell emelni, és a fekvő zárolást a tableten ellenőrizni. Ezt a lépést szándékosan nem végeztük el ebben a változatban, mert Android 16 a nagy képernyőn figyelmen kívül hagyja a fekvő zárolást, és azt a Lenovo tableten kell látni.

## Ami a projektben már kész

- Az alkalmazás azonosítója `app.weddingcue`, a verzió `1.0.0`, a verziószám `1`.
- A legkisebb Android a 13-as (API 33). A mostani cél a 35-ös. A Play feltöltéshez ez kevés, lásd lent.
- A kiadás akkor lesz aláírva, ha a `local.properties` vagy a környezet megadja a kulcstárat. A jelszó és a kulcsfájl nincs a gitben. A `.gitignore` a `*.jks` és a `*.keystore` fájlokat is kihagyja.
- Nincs hirdetés, nincs vásárlás, nincs saját szerver. A zene a tableten vagy a felhasználó saját Google Drive-ján marad.
- A hibakereső és a kiadás külön aláírás. A Playre feltett példányt a Google újra aláírja. A Drive-hoz ezért egy új SHA-1 kell, nem a mostani debug kulcs.

## 1. Fejlesztői fiók

1. Nyisd meg a [Play Console-t](https://play.google.com/console).
2. A fiók típusa szervezet legyen, ha a CloudMentor céges fiókkal tud regisztrálni. Egy 2023. november 13. után létrehozott személyes fióknál a Google a nyilvános közzététel előtt zárt tesztet kérhet: legalább 12 tesztelő, 14 napon át. Szervezeti fióknál ez a kapu általában nincs. A konzol saját üzenete a mérvadó.
3. A fejlesztő neve, amit a vásárló lát, legyen **CloudMentor**. Ezt a Play Console fiókadatainál lehet megadni. A cég hivatalos jogi neve ettől külön mező lehet. Ide nem találtunk ki címet, adószámot vagy e-mail-címet: azt a CloudMentor saját adataival kell kitölteni.
4. Az egyszeri regisztrációs díjat a Google kéri. Azt csak a fiók tulajdonosa tudja kifizetni.

## 2. Alkalmazás létrehozása

1. Új alkalmazás. Név: **WeddingCue**. Alapnyelv: magyar. Típus: alkalmazás, nem játék. Ingyenes.
2. A csomagnév a feltöltött csomagból jön: `app.weddingcue`. Kézzel ne találj ki másikat.
3. Kategória: **Zene és hang**.
4. Ország: első körben Magyarország. Ugyanott később bővíthető.
5. Célközönség: **18 éves és idősebb**. Ne essen a gyerekeknek szóló program szabálya alá. Ez egy esküvői DJ-eszköz, nem gyerekalkalmazás.

## 3. Feltöltési kulcs

A kulcsot azon a gépen hozd létre, amelyik a kiadást építi. Ne másold a git tárolóba, és ne küldd el chatben.

```bash
keytool -genkeypair -v -keystore weddingcue-upload.jks -keyalg RSA -keysize 2048 -validity 10000 -alias weddingcue
```

A `keytool` kér egy jelszót, a nevet és a szervezetet. Szervezetnek a CloudMentor nevet írd be. A fájlt tedd a tárolón kívülre, például a saját dokumentumok közé. Őrizd meg a fájlt és a jelszót. Ha elveszik, a Playre feltett frissítést csak a Google Play App Signing tudja megmenteni, és ahhoz is kell a fiók.

A `dj-wedding-player/local.properties` fájlba, a meglévő Drive-sor alá:

```properties
WEDDINGCUE_STORE_FILE=/teljes/utvonal/weddingcue-upload.jks
WEDDINGCUE_STORE_PASSWORD=a-sajat-jelszo
WEDDINGCUE_KEY_ALIAS=weddingcue
WEDDINGCUE_KEY_PASSWORD=a-sajat-jelszo
```

A `local.properties` már kimarad a gitből. Ugyanezek a nevek környezeti változóként is működnek.

A feltöltési kulcs SHA-1 ujjlenyomata:

```bash
keytool -list -v -keystore weddingcue-upload.jks -alias weddingcue
```

A `SHA1` sort másold ki. Erre a helyben telepített kiadásnál van szükség. A Playről telepített példány más ujjlenyomatot kap, azt a 6. lépés írja.

## 4. Kiadási csomag

A csomagot azon a gépen építsd, ahol a `local.properties` tartalmazza a `WEDDINGCUE_GOOGLE_WEB_CLIENT_ID` sort is. Enélkül a Drive-bejelentkezés a Playről telepített alkalmazásban nem készül el.

```bash
./gradlew bundleRelease
```

Windowson: `gradlew.bat bundleRelease`.

A kész fájl: `app/build/outputs/bundle/release/app-release.aab`. Ezt töltsd fel. APK-t a Play nem kér.

Ha a négy kulcssor hiányzik, a parancs aláíratlan csomagot készít, és a Play elutasítja. Előbb a 3. lépés.

A kicsinyítés ki van kapcsolva. Az első áruházi csomag így ugyanazt a kódot viszi, mint a mostani teszt. A verziószámot minden új feltöltésnél növelni kell a `app/build.gradle.kts` fájlban: a `versionCode` egész szám, a `versionName` a látható szám.

## 5. API 36, mielőtt a Play befogadja

A [Play cél API szabálya](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en) szerint 2026. augusztus 31. óta az új alkalmazás és a frissítés telefonon és tableten API 36-ot céloz. Az egyszer kérhető haladék 2026. november 1-jén lejárt. A mostani `targetSdk = 35` feltöltését a konzol visszadobja.

Amit ugyanabban a változtatásban kell megtenni:

1. `compileSdk` és `targetSdk` legyen 36 az `app/build.gradle.kts` fájlban.
2. A CI telepítse a `platforms;android-36` csomagot is, ne csak a 35-öst.
3. A fekvő zárolás miatt az `application` elembe kerüljön ez, amíg a felület csak fekvő tabletre készült:

```xml
<property
    android:name="android.window.PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY"
    android:value="true" />
```

Android 16 a legalább 600 dp széles képernyőn, tehát a tableten, figyelmen kívül hagyja a `sensorLandscape` zárolást, ha a cél a 36-os. A fenti sor a régi viselkedést kéri vissza. Ez átmeneti: API 37-nél a Google kiveszi. A Lenovo Tab M10 Pluson, fekvő és álló tartásban is meg kell nézni, hogy a keverő használható marad. Ezt a lépést ne a feltöltés napján, próbálkozással intézd.

A 16 KB-os memórialap külön határidő. 2027. február 1-jétől a Play nem ad ki olyan frissítést, amelynek a natív könyvtárai nincsenek 16 KB-ra igazítva. Az első csomagnál a Play Console csomagböngészője megmutatja, ha a Media3 könyvtár még a régi igazítású. Ha jelez, a Media3-at frissíteni kell, nem a saját kódot átírni.

## 6. Play App Signing és a Drive SHA-1

Az első feltöltésnél kapcsold be a **Play App Signing** szolgáltatást. A Google őrzi az alkalmazás-aláíró kulcsot. A 3. lépés kulcsa csak a feltöltést írja alá.

A Drive ezután csak akkor enged be, ha a Cloud projektben van egy Android típusú OAuth-kliens erre a csomagra és **arra** az SHA-1-re, amivel a tableten futó példány alá van írva.

1. Play Console, WeddingCue, Test and release, App signing. Másold ki az **App signing key certificate** SHA-1 sorát.
2. A Google Cloud WeddingCue projektben hozz létre egy új Android OAuth-klienst. Csomag: `app.weddingcue`. SHA-1: a Play app signing ujjlenyomata. A meglévő debug klienst ne töröld, arra a fejlesztői telepítésnek szüksége van.
3. Ha valaki a kiadást kábelen, a feltöltési kulccsal telepíti, ahhoz a 3. lépés SHA-1-jével egy harmadik Android kliens kell. A Playről letöltött példány nem ezt használja.
4. A webes kliensazonosító változatlan. Ugyanaz a `WEDDINGCUE_GOOGLE_WEB_CLIENT_ID` kerüljön bele abba a buildbe, amelyikből az AAB készül. Újra kell építeni, ha a sor a build után került a fájlba.

Az OAuth hozzájárulási képernyőn a három hatókör megmarad: `drive.readonly`, `drive.appdata`, `drive.file`. Az első a zenét olvassa. A másik kettő csak a mentés fájlját éri.

Amíg a képernyő **Tesztelés** állapotban van, csak a felvett teszt Gmail-címek tudnak Drive-hoz csatlakozni. Egy nyilvános áruházi közzétételnél ez kevés: a `drive.readonly` korlátozott hatókör, a Google ellenőrzést és érzékeny hatókörnél biztonsági felülvizsgálatot kér, mielőtt bárki más bejelentkezhet. Ezt ne kapcsold Közzétett állapotra a felülvizsgálat nélkül, és a tabletes próbát se várd el idegen fióktól.

Gyakorlati sorrend: először belső teszt, a DJ saját Gmail-je tesztfelhasználó, az OAuth marad Tesztelésben. Nyilvános élesítés csak azután, ha a CloudMentor végigvitte az OAuth-ellenőrzést, vagy ha a Drive szándékosan csak a felsorolt fiókoknak szól.

## 7. Áruházi szöveg

Rövid leírás, legfeljebb 80 karakter.

Magyar (67 karakter):

```text
Esküvői DJ lejátszó tabletre: két deck, cue pontok és Google Drive.
```

Angol (71 karakter):

```text
Wedding DJ player for a tablet, with two decks, cues, and Google Drive.
```

Teljes leírás, magyar:

```text
A WeddingCue esküvői és rendezvényi lejátszó fekvő tabletre. Két decken indítható a zene, a keverő a hangerőt, a hangszínt és a csatornákat kezeli. A szinkron a pozíciót igazítja, a tempót nem változtatja.

Cue pontból legfeljebb nyolc tehető egy számra. A lejátszási listának és a várólistának külön automatikus keverése és 0–30 másodperces átfedése van. A zene jöhet a tablet mappájából vagy a saját Google Drive-ból. A letöltött másolat a tableten marad.

A beállítások, a listák, a várólista, a cue pontok és az ütemadat menthető a tabletre, a Google-fiók rejtett tárhelyére vagy egy WeddingCue-backup.json fájlba a Drive-on. A mentés a hangfájlokat nem viszi magával.

A lejátszás a képernyő kikapcsolása után is megy. A hang kimehet a tablet hangszórójára vagy USB hangkártyára. Bluetooth MIDI-vezérlő csatlakoztatható. Bluetooth hangkimenet nincs.

Az alkalmazásnak nincs saját szervere, nincs hirdetés és nincs alkalmazáson belüli vásárlás. A közzétevő a CloudMentor.
```

Teljes leírás, angol:

```text
WeddingCue is a landscape tablet player for a wedding or another event. Two decks start the music. The mixer handles loudness, tone, and the channel faders. Sync lines up the position and does not change the tempo.

A track can hold up to eight cue points. The playlist and the queue each have their own auto mix and an overlap from 0 to 30 seconds. Music can come from a folder on the tablet or from your own Google Drive. A downloaded copy stays on the tablet.

Settings, playlists, the queue, cue points, and beat data can be saved on the tablet, in a hidden file on the Google account, or as WeddingCue-backup.json in Drive. The backup does not include the music files.

Playback continues while the screen is off. Sound can go to the tablet speaker or to a USB audio interface. A Bluetooth MIDI controller can be connected. Bluetooth is not an audio output.

The app has no server of its own, no ads, and no in-app purchases. The publisher is CloudMentor.
```

A magyar legyen az alapnyelv. Az angolt fordításként add hozzá. A konzolban a rövid és a teljes leírás külön mező.

## 8. Képek

Ezeket a tabletről kell elkészíteni. Ebben a tárolóban nincsenek áruházi képek.

- Alkalmazásikon, 512×512 PNG, 32 bites, lekerekítés nélkül. A Play maga kerekíti.
- Borítókép, 1024×500.
- Legalább két képernyőkép, fekvőben. Javasolt jelenet: a lejátszó két deckkel, a könyvtár, és a beállítások mentés része. Oldalarány 16:9, a rövidebb oldal legalább 320 pixel, a hosszabb legfeljebb 3840.
- 7 és 10 hüvelykes tablet képet is érdemes feltölteni, mert a program tabletre készült. Telefonos álló képet ne hamisíts, a felület fekvő.

## 9. Adatbiztonsági űrlap

A konzol kérdőívét a CloudMentor tölti ki. A kód alapján ezek a válaszok illenek. Ha egy kérdés mást enged, a szűkebb, igaz állítás maradjon.

Az alkalmazás nem gyűjt adatot a CloudMentor szerverére, mert ilyen szerver nincs. A következő adatok a tableten keletkeznek, és csak akkor hagyják el a készüléket, ha a felhasználó a saját Google-fiókjába vagy Drive-jára ment, vagy ha a tablet Android-mentése be van kapcsolva.

| Adat | Kell-e bejelölni | Miért |
| --- | --- | --- |
| E-mail-cím | Igen, gyűjtve, nem megosztva | A csatlakoztatott Google-fiók címe megjelenik a beállításokban. Cél: az alkalmazás működése. Nem kötelező, a Drive nélkül a helyi zene megy. |
| Fájlok és dokumentumok | Igen, ha a kérdőív a felhasználó fájljait kéri | A zene és a mentés JSON a felhasználó tárhelye. A CloudMentor nem kapja meg. |
| Hangfájlok | Helyben maradnak | A Drive-ról letöltött másolat a tablet gyorsítótárában van. A mentés nem tartalmazza a hangot. |
| Alkalmazástevékenység, hirdetésazonosító, hely | Nem | Nincs analitika, nincs hirdetés, a Bluetooth-keresés hely nélkül fut (`neverForLocation`). |
| Megosztás harmadik féllel | Nem a CloudMentor részéről | A Drive-hívás közvetlenül a Google felé megy, a felhasználó saját fiókjával. |

Titkosítás átvitel közben: igen, a Google Drive HTTPS-en megy. Törlés: a felhasználó a Beállításokban leválasztja a fiókot, a mentésfájlt a Drive-jából törli, a gyorsítótárat a Beállítások törli. A CloudMentornak nincs külön törlendő fiókja. Fiókot az alkalmazás nem hoz létre, csak a meglévő Google-fiókkal jelentkezik be a Drive-hoz. Az áruházi „fióktörlés” kérdésnél ezt írd be, ne egy üres törlőképernyőt.

Az `android:allowBackup` be van kapcsolva. A tablet saját Android-mentése a beállításokat és az adatbázist a felhasználó Google-fiókjába teheti. Ezt az adatbiztonsági lapon a biztonsági mentés kérdésénél igennek kell venni.

## 10. Adatvédelmi tájékoztató

Nyilvános közzététel előtt a Play egy bárki által nyitható webcímet kér. A szöveget egy CloudMentor oldalra kell kitenni, és a címét beírni a konzolba meg az OAuth hozzájárulási képernyőre. A szögletes részt cseréljétek a saját elérhetőségre.

Magyar szöveg:

```text
Adatvédelmi tájékoztató — WeddingCue

A WeddingCue alkalmazást a CloudMentor teszi közzé. Az alkalmazásnak nincs saját szervere.

A tabletre másolt zenefájlok, a lejátszási listák, a várólista, a cue pontok, az ütemadat és a beállítások a készüléken maradnak. A Google Drive-ot csak akkor éri el az alkalmazás, ha egy Google-fiókkal csatlakozol. Ilyenkor a Google megkapja a bejelentkezést. Az alkalmazás a fiók e-mail-címét megjeleníti, a Drive-on a zenéket olvassa, és a mentést egy rejtett fiókfájlba vagy egy WeddingCue-backup.json fájlba írja. A hangfájlokat a mentés nem tartalmazza. Ezek a fájlok a te Google-fiókodban vannak, nem a CloudMentorénál.

A Bluetooth a MIDI-vezérlő keresésére szolgál, helymeghatározásra nem. Az USB-hangkártya azonosítója a kiválasztott hangkimenet megjegyzéséhez kell, és a készüléken, illetve a saját mentésben tárolódik.

Nincs hirdetés, nincs analitika, és az alkalmazás nem hoz létre külön WeddingCue-fiókot. A Drive-ról a Beállításokban lehet leválni. A mentésfájlt a Google Drive-ban törölheted. A letöltött zenéket a Beállítások gyorsítótár-törlése veszi le a tabletről. A tablet Android-mentése a készülék saját beállítása szerint másolatot készíthet az alkalmazás adatairól.

Kapcsolat: [CloudMentor e-mail-cím]
```

Angol szöveg:

```text
Privacy notice — WeddingCue

WeddingCue is published by CloudMentor. The app has no server of its own.

Music copied onto the tablet, playlists, the queue, cue points, beat data, and settings stay on the device. The app reaches Google Drive only after you connect a Google account. Google then receives the sign-in. The app shows the account email, reads your music on Drive, and writes a backup to a hidden account file or to WeddingCue-backup.json. The backup does not include the music files. Those files stay in your Google account, not with CloudMentor.

Bluetooth is used to find a MIDI controller, not for location. The USB audio device id is stored so the selected output can be remembered, on the device and in your own backup.

There are no ads, no analytics, and no separate WeddingCue account. Disconnect Google Drive in Settings. Delete the backup file in Google Drive. Clear the cache in Settings to remove downloaded music from the tablet. The tablet’s own Android backup may copy the app data, according to the device settings.

Contact: [CloudMentor email address]
```

## 11. Tartalom, hirdetés, hozzáférés

- Hirdetés: nincs.
- Alkalmazáson belüli vásárlás: nincs.
- Hírek, pénzügy, egészség, kormányzati funkció: nincs.
- Tartalomminősítés: töltsd ki az IARC kérdőívet. Nincs erőszak, nincs felhasználók közti üzenet, nincs helymegosztás, a felhasználó a saját zenéjét tölti be. A kapott besorolást ne írd át.
- Alkalmazás-hozzáférés az ismertetőnek: külön jelszó nem kell. A lejátszó a tablet saját fájljaival bejelentkezés nélkül kipróbálható. A Drive csak tesztfelhasználónak működik, amíg az OAuth Tesztelésben van. Ezt írd az ismertető megjegyzésébe, és adj meg egy teszt Gmail-t, ha a Google a Drive-ot is meg akarja nyitni.
- Előtérszolgáltatás: típusa médialejátszás. Azért kell, hogy a zene a képernyő kikapcsolása után is menjen. A konzol külön nyilatkozatot kér erre. Az indok: esküvői lejátszás, a szolgáltatás a lejátszás idejére fut, és a leállítással megszűnik.
- Engedélyek a csomagban: internet, hálózat állapota, ébren tartás, értesítés, előtérszolgáltatás, médialejátszás, hanglejátszás beállítása, Bluetooth-csatlakozás és Bluetooth-keresés hely nélkül. Nincs általános fotó- vagy zenemappa-engedély. A mappát a rendszer fájlválasztója adja.

## 12. Feltöltés és közzététel

1. Play Console, WeddingCue, tesztelés, belső teszt. Töltsd fel az `app-release.aab` fájlt. A kiadási jegyzet lehet: „Első tabletés próba.”
2. Tedd tesztelőnek a tableten használt Google-fiókot. A kapott linken telepítsd. A Drive-nál ennek a fióknak az OAuth tesztfelhasználói között is szerepelnie kell, és a Play app signing SHA-1-nek a Cloud projektben.
3. Próbáld végig: helyi zene, USB-hang, MIDI, Drive-ról letöltés, mentés mindhárom helyre, visszaállítás, magyar és angol, sötét és világos téma.
4. Csak utána jöhet a nyilvános élesítés, ha az 5. lépés API 36-os csomagja megvan, a 8. képek megvannak, a 10. webcím él, és a 6. lépés OAuth-döntése tisztázott.

A belső teszt nem látszik az áruházban. A nyilvános közzététel után a CloudMentor neve a WeddingCue alatt jelenik meg.
