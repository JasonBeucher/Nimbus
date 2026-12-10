# Nimbus

## Sous-titres externes

Pendant la lecture, ouvre **Sous-titres → Rechercher des sous-titres externes**. Choisis la langue, puis un résultat : Nimbus télécharge la piste dans Jellyfin et l’active sans changer la position de lecture. Elle reste ensuite disponible dans les sous-titres du film ou de l’épisode. La recherche et le choix de langue fonctionnent aussi à la télécommande.

Installe et configure un fournisseur de sous-titres dans Jellyfin (par exemple le plugin OpenSubtitles, avec son compte), puis active-le pour les médiathèques concernées. Nimbus réutilise cette configuration ; aucune clé de fournisseur supplémentaire n’est nécessaire dans Nimbus.

## Version TV

L'interface se pilote entièrement à la télécommande : flèches, OK, Retour, et touches lecture/pause, avance et retour rapides.

- **Essayer au clavier** : ouvre `http://127.0.0.1:3000/?tv` (flèches, Entrée, Échap pour Retour).
- **Sur Android TV** (Freebox Pop, Chromecast, Shield…) : l'appli `android-tv/` affiche Nimbus en plein écran.

### Préparer le serveur

L'appli TV doit pouvoir joindre Nimbus sur le réseau local : dans `.env`, mets `HOST=0.0.0.0`, puis relance `npm start`.
Le port (3000 par défaut) doit être ouvert dans le pare-feu du PC.

### Installer l'appli sur la TV

Active le débogage réseau sur la TV (Paramètres > Préférences de l'appareil > À propos : appuie 7 fois sur « Build »,
puis Options pour les développeurs > Débogage USB / réseau), puis :

```bash
cd android-tv
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew assembleDebug
adb connect 192.168.1.79:5555   # accepte la demande qui s'affiche sur la TV
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Au premier lancement, l'appli ouvre l'instance de l'Unraid, `https://nimbus.spookiss.fr` (Caddy sur Unraid). Ce nom répond
à la maison, et hors de chez soi une fois le VPN WireGuard de la Freebox activé. Pour une autre adresse : touche **Menu**
de la télécommande, ou `./gradlew assembleDebug -PnimbusServer=http://192.168.1.14:3000`. Une adresse IP tapée sans
`http://` reste en HTTP, un nom passe en HTTPS.

L'instance qui sert la TV doit avoir `index.html`, `tv.js` et `server.js` à jour : sans `tv.js`, la page s'affiche en version ordinateur.

### Accueil TV (launcher) pour un téléphone en box

`android-tv/home/` est un écran d'accueil Android pour un téléphone branché sur une TV (copie d'écran HDMI), dans la
mise en page de l'accueil Apple TV : l'image plein écran change selon la tuile (les films de Nimbus et la reprise pour
Nimbus, l'appli elle-même pour les autres), un dock givré avec les applis épinglées, les autres applis en rangées
dessous. ▲ sur Nimbus ouvre le film en grand ; OK ouvre ; ▼ descend dans les rangées ; Retour remonte ; Home y ramène
toujours ; Menu épingle ou retire l'appli sous le focus. Les icônes Android à deux calques deviennent des tuiles pleines. Les films viennent de `/api/home` de `https://nimbus.spookiss.fr`
(autre adresse : `-PnimbusServer=…`). Ses polices (Figtree, Bricolage Grotesque, licence OFL) sont incluses dans
`assets/home/fonts/` : l'accueil ne contacte jamais Google Fonts.

```bash
cd android-tv
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :home:assembleDebug :app:assembleDebug
adb install -r home/build/outputs/apk/debug/home-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell cmd package set-home-activity fr.spookiss.nimbus.home/.HomeActivity
```

L'appli Nimbus accepte d'être ouverte sur une fiche ou une lecture : `--es open '#/titre/<id>'` (ou `#/lecture/<id>`).

#### Éteindre l'écran du téléphone (la TV continue)

`android-tv/home/panel/` contient un petit service qui éteint la dalle du téléphone tant qu'une TV est branchée,
sans mettre le téléphone en veille : l'image continue en HDMI. Il tourne avec les droits du débogage (adb), donc
il faut le relancer après chaque redémarrage du téléphone, téléphone joignable en adb :

```bash
android-tv/home/panel/install.sh 192.168.1.122:5555
```

Dans l'accueil, la tuile « Écran du téléphone » le rallume ou l'éteint (OK) et dit si le service tourne.

### Console (jeux rétro) pour la même box

`android-tv/console/` est l'appli « Console » (`fr.spookiss.nimbus.console`) : elle range les jeux du dossier
`Console/` du téléphone, un écran par console à la manière de son propre menu (la Wii ses chaînes, la PlayStation
ses cartes mémoire, la PSP son menu en croix, la DS le menu HOME de la 3DS, la GameCube ses mini-disques ; les portables
leur écran entre la croix et les boutons ; les consoles qui n'avaient pas de menu à la façon de leurs rééditions
Mini, ou d'après leurs cartouches), avec un carrousel de consoles en haut pour passer de l'une à l'autre, et lance chaque jeu dans son émulateur. Elle ne contacte rien : une
jaquette est une image locale (`Console/covers/<nom du fichier du jeu>.png`, `.jpg` ou `.webp`, ou une image du même
nom à côté du jeu), sinon une image tirée du titre du jeu (un personnage en pixels, aux couleurs de la console).

Un sous-dossier par console, créés au premier lancement avec un `LISEZ-MOI.txt` :

| Dossier | Console | Émulateur (cœur RetroArch) |
|---|---|---|
| `nes`, `snes`, `n64` | NES, Super Nintendo, Nintendo 64 | RetroArch (FCEUmm, Snes9x, Mupen64Plus-Next) |
| `gb`, `gbc`, `gba` | Game Boy, Game Boy Color, Game Boy Advance | RetroArch (Gambatte, mGBA) |
| `md`, `sms`, `gg` | Mega Drive, Master System, Game Gear | RetroArch (Genesis Plus GX) |
| `psx`, `pce`, `a2600` | PlayStation, PC Engine, Atari 2600 | RetroArch (SwanStation, Beetle PCE Fast, Stella 2014) |
| `nds` | Nintendo DS | DraStic |
| `psp` | PSP | PPSSPP |
| `gc`, `wii` | GameCube, Wii | Dolphin |

Les émulateurs viennent du Play Store : dans l'onglet « Émulateurs », OK ouvre la fiche, il reste à appuyer sur
Installer. Les cœurs RetroArch se téléchargent dans RetroArch : Charger un cœur → Télécharger un cœur. RetroArch du
Play Store n'a aucun accès aux fichiers : la Console lui passe le jeu en `content://` avec un droit de lecture sur son
dossier (il faut RetroArch 1.22 ou plus récent) ; une version de RetroArch qui lit les fichiers reçoit le chemin.
Testé avec RetroArch 1.22.2 (NES, Game Boy, Game Boy Color) ; DraStic, PPSSPP et Dolphin ne sont pas encore testés.

Manette : croix ou stick pour se déplacer, A ou Start pour OK, B pour Retour (une chaîne Wii ouverte se ferme, puis
le carrousel des consoles prend la main, puis on quitte), L1 et R1 pour la console précédente ou suivante. Dans RetroArch, les commandes tactiles se cachent dès
qu'une manette est branchée, et le joueur 1 a A sur A et B sur B (au lieu des positions Nintendo), menus compris.

#### Steam Controller (modèle 2026, récepteur « Puck »)

Sans Steam, le Steam Controller reste en « mode bureau » : le téléphone n'y voit qu'un clavier et une souris
(A = Entrée, B = Échap, croix = flèches ; X, Y, gâchettes hautes et sticks n'envoient rien). `android-tv/console/steampad/`
contient un petit service qui fait ce que fait le pilote de SDL : il lit la manette sur le récepteur USB, coupe le
mode bureau et la présente à Android comme une vraie manette (disposition Xbox, deux sticks, gâchettes analogiques).
Le bouton Steam ramène à l'accueil depuis n'importe quelle appli ; le bouton « … » ouvre le menu de RetroArch en jeu.
Comme le service qui éteint l'écran, il tourne avec les droits du débogage : à relancer après chaque redémarrage du
téléphone, téléphone joignable en adb.

```bash
android-tv/console/steampad/install.sh 192.168.1.122:5555
```

Son journal est dans `/data/local/tmp/nimbus-steampad.log` (« manette 1 connectée »). S'il est arrêté, débrancher et
rebrancher le récepteur rend le mode bureau.

```bash
cd android-tv
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :console:assembleDebug
adb install -r console/build/outputs/apk/debug/console-debug.apk
adb shell appops set fr.spookiss.nimbus.console MANAGE_EXTERNAL_STORAGE allow
adb push "Nova the Squirrel.nes" /storage/emulated/0/Console/nes/
```

Sans l'accès à tous les fichiers (la ligne `appops`), la Console affiche « Autoriser », qui ouvre le réglage. Jeux de
test, libres et diffusés gratuitement par leurs auteurs : µCity (AntonioND, GPLv3), Libbet and the Magic Floor
(pinobatch, zlib), Nova the Squirrel (NovaSquirrel, GPL-3.0), Thwaite (pinobatch, GPL-3.0).
