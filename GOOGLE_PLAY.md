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

A kiadási csomag R8-cal tömörítve készül. A hibakereső csomag nem. A látható verzió most `1.0.0`, a verziószám `1`. Ugyanez jelenik meg a Beállítások alján. Minden új feltöltésnél növeld a `versionCode` egész számot az `app/build.gradle.kts` fájlban, és írd át a `versionName` értéket.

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

A 16 KB-os memórialap külön határidő. 2027. február 1-jétől a Play nem ad ki olyan frissítést, amelynek a natív könyvtárai nincsenek 16 KB-ra igazítva. Az első csomagnál a Play Console csomagböngészője megmutatja, ha egy natív könyvtár még a régi igazítású. Ha jelez, azt a könyvtárat kell frissíteni, nem a saját kódot átírni.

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

A bemásolható magyar és angol szöveg a `docs/play` mappában van. Az alapnyelv a magyar, az angol a fordítás. A rövid és a teljes leírás külön mező a konzolban.

- `docs/play/hu/aruhazi-szoveg.md`
- `docs/play/en/store-listing.md`

## 8. Képek

Ezeket a tabletről kell elkészíteni. Ebben a tárolóban nincsenek áruházi képek.

- Alkalmazásikon, 512×512 PNG, 32 bites, lekerekítés nélkül. A Play maga kerekíti.
- Borítókép, 1024×500.
- Legalább két képernyőkép, fekvőben. Javasolt jelenet: a lejátszó két deckkel, a könyvtár, és a beállítások mentés része. Oldalarány 16:9, a rövidebb oldal legalább 320 pixel, a hosszabb legfeljebb 3840.
- 7 és 10 hüvelykes tablet képet is érdemes feltölteni, mert a program tabletre készült. Telefonos álló képet ne hamisíts, a felület fekvő.

## 9. Adatbiztonsági űrlap

A konzol kérdőívének válaszai:

- `docs/play/hu/adatbiztonsag.md`
- `docs/play/en/data-safety.md`

## 10. Adatvédelmi tájékoztató

Nyilvános közzététel előtt a Play egy bárki által nyitható webcímet kér. A kész szöveg:

- `docs/play/hu/adatvedelmi-tajekoztato.md`
- `docs/play/en/privacy-policy.md`

A magyar oldalt tedd ki nyilvános címre, az angolt mellé. A címet írd be a Play Console-ba és az OAuth hozzájárulási képernyőre.

Az ellenőrzés, az engedélyek és a tartalomminősítés válaszai a `docs/play/hu/felulvizsgalat.md` és a `docs/play/en/review.md` fájlban vannak. A mappa tartalmát a `docs/play/README.md` sorolja.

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
3. Próbáld végig: helyi zene, hangkimenet (tablet, jack, Bluetooth, USB, USB-C, amelyik csatlakozik), MIDI, Drive-ról letöltés, mentés mindhárom helyre, visszaállítás, magyar és angol, sötét és világos téma. A Beállítások alján a verziónak 1.0.0 (1) kell lennie.
4. Csak utána jöhet a nyilvános élesítés, ha az 5. lépés API 36-os csomagja megvan, a 8. képek megvannak, a 10. webcím él, és a 6. lépés OAuth-döntése tisztázott.

A belső teszt nem látszik az áruházban. A nyilvános közzététel után a CloudMentor neve a WeddingCue alatt jelenik meg.
