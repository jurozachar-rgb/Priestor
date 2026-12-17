# Priestor

Jednoduchý zdieľaný to-do list pre Android a web (https://priestor.jurajzachar.sk). Oblasti (Domov, Nákup, Chata, Dovolenka…) s vlastnými sekciami,
úlohy s nepovinným termínom a pripomienkami, archív urobených úloh. Každú oblasť vidia iba ľudia, ktorých do nej pozvete.
Poradie úloh sa dá meniť ťahaním (v telefóne podržať prst na úlohe alebo chytiť úchyt vpravo, na webe ťahať myšou).
Pri písaní novej úlohy aplikácia po 2 znakoch ponúkne, čo už v oblasti niekedy bolo (aj z archívu) – napr. „pec“ → Pečivo.
Oblasti aj činnosti majú na výber 20 farieb.

**Dnes** – termíny zo všetkých oblastí na jednom mieste: po termíne, dnes a najbližších 7 dní.

**Opakované úlohy** – úloha s termínom sa môže opakovať (každý týždeň, každé 3 mesiace, vlastné…). Po odškrtnutí sa sama
vytvorí znova. Zmeškané termíny sa preskočia, ďalší je vždy až po dnešnom dni.

**Kto to urobí** – v zdieľanej oblasti sa dá úloha priradiť konkrétnemu členovi; termín pripomenie iba jemu.

**Widget (Android)** – jedna oblasť alebo Dnes na ploche telefónu, úlohy sa odškrtávajú priamo v ňom.

**Upozornenia na nové úlohy (Android)** – zapínajú sa v menu zdieľanej oblasti, pre každú oblasť a každý telefón zvlášť.

**Kalendár činností** – zapisujete si, kedy ste čo robili (kosenie, polievanie, výmena oleja…). Mesačný kalendár
s farebnými bodkami a pod ním súhrn vybranej činnosti: všetky termíny pod sebou, počet, kedy naposledy a ako často.
Pri činnosti sa dá nastaviť interval (napr. olej každých 365 dní) – keď od posledného záznamu ubehne, príde pripomienka.
Každú činnosť možno zdieľať pozvánkou rovnako ako oblasť.

**Checklisty** – zoznamy na kontrolu, či máte všetko (napr. balenie na dovolenku). Zoznamov môže byť viac, položky sa dajú
posúvať hore a dole, upraviť a zmazať. Zaškrtnutá položka zostáva na svojom mieste; tlačidlo „Vyčistiť zaškrtnutia“
naraz odškrtne všetky. Z checklistu sa dá vytvoriť kópia. Aj checklist možno zdieľať pozvánkou.

**Technológie:** Kotlin, Jetpack Compose (Material 3), Firebase Auth (prihlásenie Google) a Cloud Firestore.
Webová aplikácia (React + Firebase, rovnaké dáta a funkcie ako v Androide) je v priečinku `web/`,
statické stránky (zásady súkromia, assetlinks) v `docs/`. Obe sa zverejňujú spolu na https://priestor.jurajzachar.sk.

## Ako to funguje

| Časť | Kde |
|---|---|
| Dáta a synchronizácia | `app/src/main/java/sk/kvz/priestor/data/Repo.kt` |
| Prihlásenie | `auth/GoogleAuth.kt` |
| Pripomienky (lokálne v telefóne) | `reminders/Reminders.kt` |
| Kontrola na pozadí, upozornenia na nové úlohy | `sync/` |
| Widget | `widget/` |
| Opakovanie (rovnaké pravidlá v oboch) | `data/Repeat.kt`, `web/src/repeat.ts` |
| Obrazovky | `ui/` |
| Bezpečnostné pravidlá databázy | `firebase/firestore.rules` |
| Zostavenie (GitHub Actions) | `.github/workflows/build.yml` |
| Webová aplikácia | `web/src/` (dáta: `web/src/repo.ts`, konfigurácia Firebase: `web/src/config.ts`) |
| Kontrola vo vetvách pred zlúčením | `.github/workflows/check.yml` |
| Zverejnenie webu (GitHub Pages) | `.github/workflows/web.yml` |

Štruktúra databázy:

```
spaces/{id}               názov, vlastník, členovia, mená členov, sekcie, farba, interval (činnosť: dni medzi pripomienkami)
spaces/{id}/tasks/{id}    úloha: názov, poznámka, sekcia, termín, hotovo, kto pridal/splnil, order (ručné poradie),
                          repeat (opakovanie, napr. 1w, 1m@31), assignee (ID člena, ktorému patrí)
spaces/{id}/entries/{id}  záznam v kalendári činností: dátum (RRRR-MM-DD), poznámka, kto zapísal
                          (iba v oblastiach s kind = "log" – to sú činnosti, v zozname oblastí sa nezobrazujú)
                          Checklist je oblasť s kind = "checklist"; položky sú v tasks (done = zaškrtnuté).
invites/{KÓD}             pozvánka do oblasti, platí 7 dní
```

Pripomienky: termín s časom → hodinu vopred a v čase termínu; termín bez času → deň vopred o 18:00 a v deň termínu o 8:00.
Činnosť s intervalom → o 8:00 v deň, keď interval uplynie.

**Kontrola na pozadí.** Appka nemá vlastný server. Telefón sa každých približne 15 minút sám spýta databázy, čo pribudlo;
keď dlho leží bez pohybu, môže to trvať dlhšie. Jeden telefón tým minie rádovo tisíce čítaní denne (bezplatný limit je
50 000 denne pre všetkých spolu), čo stačí rodine, nie verejnej aplikácii. Pre okamžité upozornenia alebo viac používateľov
treba prejsť na Firebase Cloud Functions (platený plán Blaze s kartou).

## Nastavenie Firebase (raz)

1. [console.firebase.google.com](https://console.firebase.google.com) → **Create project** „priestor“ (Analytics netreba).
2. **Firestore Database → Create database** → región **eur3 (Europe)** → production mode.
3. **Firestore → Rules** → vložiť obsah `firebase/firestore.rules` → **Publish**.
4. **Authentication → Get started → Google** → zapnúť, uložiť.
5. **Project settings → Add app → Android**: package name `sk.kvz.priestor`,
   SHA-1 testovacieho kľúča: `1B:A3:47:90:17:4A:05:B2:3C:73:29:EC:90:72:0F:42:44:B0:42:C4`
6. `google-services.json` je v `app/`.
7. Po každom nahratí kódu sa APK zverejní na
   https://github.com/jurozachar-rgb/Priestor/releases/latest/download/Priestor.apk

Zabezpečenie je popísané v [SECURITY.md](SECURITY.md).

**Automatické zverejnenie pravidiel databázy:** po každej zmene v `firebase/` workflow „Test pravidiel Firestore“
pravidlá otestuje a ak prejdú, sám ich zverejní. Potrebuje GitHub secret `FIREBASE_SERVICE_ACCOUNT` – JSON kľúč
servisného účtu `priestor-rules-deploy` s rolami *Firebase Rules Admin* a *Service Usage Consumer*
(Google Cloud konzola → IAM → Service accounts). Bez secretu sa krok preskočí a pravidlá treba vložiť ručne.

## Pred zverejnením na Google Play

- Nastaviť vlastný podpisový kľúč podľa [SECURITY.md](SECURITY.md#vlastný-podpisový-kľúč) – potom vznikne aj balík `.aab`
  (artefakt `priestor-play-aab`).
- Do Firebase pridať SHA-1 kľúča Play App Signing (Play Console → Test and release → App integrity).
- Zapnúť Firebase App Check (Play Integrity) – viď SECURITY.md.
- Doplniť údaje firmy a kontakt v `docs/privacy/index.html` a SHA-256 Play kľúča v `docs/.well-known/assetlinks.json`.

## Nastavenie webu (raz)

1. **Firebase → Project settings → Your apps → Add app → Web (</>)**, názov „Priestor web“ (Hosting netreba).
   Hodnoty `apiKey` a `appId` z konfigurácie vložiť do `web/src/config.ts`.
2. **Firebase → Authentication → Settings → Authorized domains → Add domain:** `priestor.jurajzachar.sk`.
3. **WebHouse → DNS domény jurajzachar.sk:** záznam `CNAME`, názov `priestor`, hodnota `jurozachar-rgb.github.io.`
4. **GitHub → Settings → Pages:** Source „GitHub Actions“, Custom domain `priestor.jurajzachar.sk`, zapnúť Enforce HTTPS.
5. Po každom nahratí zmien vo `web/` alebo `docs/` sa web zverejní sám (workflow „Web“).

Lokálne spustenie: `cd web && npm install && npm run dev`.
Pripomienky termínov fungujú iba v Android aplikácii; web úlohy po termíne vyznačí červenou.
