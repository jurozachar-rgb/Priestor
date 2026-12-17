# Zabezpečenie aplikácie Priestor

## Prístup k dátam
- **Prihlásenie iba cez Google účet** (Firebase Authentication). Aplikácia nikdy nevidí heslo.
- **Pravidlá databázy** (`firebase/firestore.rules`) sa vyhodnocujú na serveri Google, nie v aplikácii,
  takže ich nemožno obísť upravenou aplikáciou ani priamym volaním API:
  - oblasť a jej úlohy vidí a mení iba člen oblasti,
  - každý zápis má pevne určené polia, typy a maximálne dĺžky (výnimka: obsah zoznamu sekcií, kde pravidlá strážia iba počet;
    chybné údaje od iného člena aplikácia ignoruje),
  - autor úlohy sa nedá sfalšovať ani zmeniť,
  - člen mení iba svoje meno, vlastník môže odoberať členov, mazať oblasť môže iba vlastník,
  - do oblasti sa dá pridať iba sám seba a iba s platnou pozvánkou,
  - pozvánka má 8-znakový náhodný kód (~10^12 kombinácií) a platí najviac 7 dní,
  - keď vlastník odoberie člena, prestanú platiť všetky dovtedy vytvorené pozvánky (odobratý sa nevráti starým kódom),
    a pozvánka neplatí ani vtedy, keď jej autor už nie je členom,
  - všetko ostatné je zakázané.
- Zobrazované meno si každý člen určuje sám (z účtu Google), overené je iba jeho interné ID.
- Pozvať ďalších ľudí môže ktorýkoľvek člen, nielen vlastník.
- Pravidlá sú pokryté automatickými testmi (`firebase/test`), ktoré bežia v emulátore pri každej zmene.

## Web
- Content Security Policy: prehliadač spustí iba vlastný kód aplikácie a prihlásenie Google, dáta odošle iba do Firebase.
- Web sa odmietne zobraziť vložený v ráme cudzej stránky (clickjacking).
- Verzie knižníc sú pevne dané súborom `package-lock.json`.

## Android
- Iné aplikácie v telefóne nemôžu cez verejnú aktivitu otvoriť ľubovoľnú obrazovku ani ju zhodiť neplatným vstupom;
  príjemca udalostí po reštarte nie je verejný.

## Prenos a uloženie
- Komunikácia výhradne cez HTTPS/TLS (nešifrovaná komunikácia je v aplikácii zakázaná).
- Dáta sú vo Firestore v regióne EÚ, šifrované v pokoji (Google).
- Lokálna kópia v telefóne je v súkromnom priestore aplikácie a pri odhlásení či zmazaní účtu sa vymaže.
- Zálohovanie dát aplikácie do cloudu a prenos na iné zariadenie sú vypnuté.
- Notifikácie na zamknutej obrazovke nezobrazujú názov úlohy.
- Widget ukazuje názvy úloh na ploche telefónu – pridáva ho iba používateľ a po odhlásení sa vyprázdni.

## Zostavenie aplikácie
- Zverejňovaná verzia je ostrá (release): nie je ladiaca, kód je zmenšený a zatemnený (R8), ladiace logy sú odstránené.
- **Otvorené riziko:** kým nie je nastavený vlastný kľúč, APK je podpísané testovacím kľúčom, ktorý je aj s heslom
  vo verejnom repozitári. Ktokoľvek ním môže podpísať upravenú aplikáciu a Android ju prijme ako aktualizáciu
  tej pravej. Dovtedy inštalujte APK iba z odkazu na GitHub releases.
- Súbor `app/google-services.json` nie je tajný – je súčasťou každej nainštalovanej aplikácie.
  Ochranu dát zabezpečujú pravidlá databázy.

## Vlastný podpisový kľúč
Na Windows stačí stiahnuť a spustiť `tools/podpisovy-kluc.ps1`:
`powershell -ExecutionPolicy Bypass -File .\podpisovy-kluc.ps1`

Skript vytvorí kľúč iba na vašom počítači (Dokumenty → Priestor-kluc) a krok za krokom otvorí Firebase a GitHub
a pripraví do schránky, čo treba vložiť. Sám nič neposiela. Poradie krokov je dôležité:
1. Heslo uložiť do správcu hesiel.
2. SHA-1 pridať vo Firebase (Project settings → Android aplikácia) – inak sa v novej verzii nedá prihlásiť.
3. GitHub → Settings → Secrets and variables → Actions: `SIGNING_KEYSTORE` (súbor v base64) a `SIGNING_PASSWORD`.
4. Spustiť workflow Build. V telefónoch treba starú aplikáciu raz odinštalovať a nainštalovať novú
   (dáta sú v cloude, po prihlásení sa vrátia).
5. SHA-256 doplniť do `docs/.well-known/assetlinks.json` – inak odkazy s pozvánkou neotvoria aplikáciu.
6. Potom z Firebase aj z `assetlinks.json` odstrániť odtlačky testovacieho kľúča.

Súbor `.jks` ani heslo nikdy nedávať do repozitára ani do chatu.

## Pred zverejnením na Google Play
- Zapnúť **Firebase App Check** s Play Integrity a vynútiť ho pre Firestore aj Authentication
  (overí, že požiadavky prichádzajú iba z originálnej aplikácie z Google Play).
- Zapnúť **Play App Signing** a do Firebase pridať SHA-1 kľúča z Play Console.
- Z Firebase odstrániť SHA-1 testovacieho (debug) kľúča.
