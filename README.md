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
toujours ; Menu (ou Y sur la manette) maintenu une seconde épingle ou retire l'appli sous le focus. OK (ou A) maintenu
ouvre les options de l'appli sous le focus : Déplacer (← → puis OK), Retirer de la rangée du haut ou Épingler, Fermer
(arrêt complet par le service de la box), Infos sur l'appli, Désinstaller (Android demande confirmation). Les tuiles ne
montrent que le logo de chaque appli, sur ses couleurs ; celles de Nimbus (le « n ») et de la Console (la manette sur
un dégradé rose, rouge et orange) sont dessinées par l'accueil. La tuile Console fait défiler en plein écran les jeux
qui ont une image, lus dans la bibliothèque de la Console (l'accueil a sa permission
`fr.spookiss.nimbus.console.LIBRARY`, réservée aux applis signées comme elle) : la capture du jeu en fond (telle quelle si
elle est assez grande pour la TV ; sinon en gros pixels nets pour les consoles en pixels, NES à Game Boy Advance, et
floutée en halo de ses couleurs pour les consoles 3D) et sa jaquette debout à droite, comme une boîte en rayon ; un
jeu sans aucune image prend l'image de secours `assets/home/fonds/console.jpg` (hors de git).
▲ puis « Jouer » lance le jeu directement dans son émulateur (`fr.spookiss.nimbus.console.PLAY`, l'activité
PlayActivity de la Console) ; s'il manque l'émulateur ou l'accès aux fichiers, la Console s'ouvre pour régler ça. Les icônes Android à deux calques deviennent des tuiles pleines. Les films viennent de `/api/home` de `https://nimbus.spookiss.fr`
(autre adresse : `-PnimbusServer=…`). Ses polices (Figtree, Bricolage Grotesque, licence OFL) sont incluses dans
`assets/home/fonts/` : l'accueil ne contacte jamais Google Fonts.

```bash
cd android-tv
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :home:assembleDebug :app:assembleDebug
adb install -r home/build/outputs/apk/debug/home-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell cmd package set-home-activity fr.spookiss.nimbus.home/.HomeActivity
```

L'appli Nimbus accepte d'être ouverte sur une fiche, une lecture ou la recherche : `--es open '#/titre/<id>'` (ou
`#/lecture/<id>`, ou `#/recherche`).

#### Clavier à la télécommande

Le clavier Samsung ne se pilote qu'au doigt. Sur la TV, le clavier est **LeanKeyboard** (Play Store,
`org.liskovsoft.androidtv.rukeyboard`, du même auteur que SmartTube) : il se parcourt aux flèches et OK, à la
télécommande comme à la manette. Une fois installé, l'activer une seule fois :

```bash
adb shell ime enable org.liskovsoft.androidtv.rukeyboard/com.liskovsoft.leankeyboard.ime.LeanbackImeService
```

Le service de la box (plus bas) le choisit ensuite quand une TV arrive et rend le clavier d'avant quand elle part. À la
main : `adb shell ime set <clavier>` (celui de Samsung : `com.samsung.android.honeyboard/.service.HoneyBoardService`).

#### Centre de contrôle

Le dock ne garde que les applis. ▲ depuis le dock (ou depuis le film ouvert en grand) monte jusqu'à la pastille du
profil en haut à droite ; OK y ouvre le Centre de contrôle, dans la mise en page de celui de l'Apple TV : des
commandes en verre au-dessus de l'écran flouté. Retour le referme.

- **Résolution** : OK ouvre le choix. **Automatique** (par défaut) dessine l'image à la résolution de l'écran
  branché, détectée à chaque branchement : 1440p sur un écran 1440p, 4K sur une TV 4K (2160 lignes au plus, la
  limite d'Android sur ce téléphone). **4K**, **1440p** et **1080p** la forcent, TV ou pas. Tout garde la même taille
  à l'écran ; la 4K demande 2,25 fois plus de pixels que le 1440p au téléphone.
- **Wi-Fi** (nom du réseau ; OK ouvre les réglages Wi-Fi), **Ne pas déranger** (plus de notifications sur la TV),
  **Son** (sortie et volume ; OK ouvre le volume), **Minuterie** (OK : 15, 30, 60, 90, 120 min, puis désactivée ;
  à la fin, veille : la TV n'a plus d'image ; une touche de la manette ou le bouton du téléphone la rallume).
- Boutons ronds : **Manette** (mode manette ou clavier et souris, via steampad), **Écran du téléphone** (allumé ou
  éteint), **Réglages** d'Android, **Rechercher** dans Nimbus.

#### Le service de la box (écran du téléphone, résolution, clavier, minuterie)

`android-tv/home/panel/` contient un petit service qui éteint la dalle du téléphone tant qu'une TV est branchée,
sans mettre le téléphone en veille : l'image continue en HDMI. Il règle la résolution d'Android (`wm size` et
`wm density`) sur celle de la TV à chaque branchement, ou sur celle choisie dans le Centre de contrôle (gardée dans
`/data/local/tmp/nimbus-res`). Il change aussi de clavier : LeanKeyboard (pour la télécommande et la manette) quand
une TV arrive, s'il est installé et activé ; au départ de la TV, le clavier d'avant revient (gardé dans
`/data/local/tmp/nimbus-ime-phone`, sinon celui de Samsung). Android garde un volume média par sortie : quand une TV
arrive et que le son part vers elle, un volume HDMI à 0 (écran jamais vu, ou moniteur sans haut-parleurs) est remis à
9 sur 15, sans panneau de volume par-dessus l'image ; un autre volume, choisi par l'utilisateur, reste tel quel. Il
met aussi la box en veille à la fin de la minuterie,
puis retire l'écran de verrouillage au réveil quand Smart Lock garde déjà le téléphone déverrouillé (sinon Android demande le mot de passe comme d'habitude), et donne le nom du
réseau Wi-Fi. Il tourne avec les droits du débogage (adb), qu'aucune appli n'a : on l'installe depuis l'ordinateur,
téléphone joignable en adb, et le même script autorise l'accueil à gérer « Ne pas déranger » :

```bash
android-tv/home/panel/install.sh 192.168.1.122:5555
```

Les commandes qui en dépendent s'affichent en grisé quand il ne tourne pas.

Après un redémarrage du téléphone, l'accueil relance seul ce service et celui de la manette Steam
(`BoxStarter.java`) : il parle adb au téléphone lui-même, comme un ordinateur, et lance `panel/boot.sh`
(`/data/local/tmp/nimbus-boot.sh`). Il allume pour cela le débogage sans fil (permission donnée par `install.sh`),
s'y connecte, remet adb sur le port 5555 (l'ordinateur retrouve le téléphone comme avant), puis lance les services ;
il le refait dès qu'un service s'est arrêté, à chaque retour sur l'accueil. La première fois, Android demande
d'autoriser l'accueil comme un ordinateur : cocher « Toujours autoriser ». Il faut que le téléphone soit en Wi-Fi sur
un réseau déjà autorisé pour le débogage sans fil. Son journal :
`adb shell run-as fr.spookiss.nimbus.home cat files/box-starter.log`.

### YouTube TV (l'interface TV de YouTube, sans pubs) pour la même box

Vanced n'existe plus et ReVanced ne modifie que l'appli YouTube du téléphone, pas celle des TV. `android-tv/youtube/`
(« YouTube TV », `fr.spookiss.nimbus.youtube`) ouvre donc l'interface que YouTube montre aux TV,
`https://www.youtube.com/tv`, en plein écran : la page se présente comme l'appli YouTube d'une Android TV, et la
WebView lui ouvre Widevine (sans lui, YouTube refuse toute vidéo, « This video format is not supported »).
Télécommande et manette comme sur une TV : flèches, OK (ou A), Retour (ou B), Start pour lecture/pause ; Retour depuis
l'écran des comptes rend la main à l'accueil. Connexion à la manière des TV : un code à saisir sur `yt.be/activate`
depuis le téléphone ou l'ordinateur (ou « Regarder en tant qu'invité »).

Les pubs (`assets/tv.js`, chargé avant les scripts de YouTube) :

- retirées des réponses de YouTube avant que l'interface les lise : tuiles sponsorisées, bannière sponsorisée en haut
  de l'accueil, anciennes coupures pub du lecteur (`adPlacements`, `playerAds`) ;
- les « emplacements » de pub du lecteur (`adSlots`) doivent rester : sans eux, la vidéo ne démarre jamais. Leur pub
  se charge, mais elle est menée à sa fin dès qu'elle joue, son coupé (une pub est une vidéo dont la durée n'est pas
  celle de la vidéo demandée) ; la vidéo suit quelques secondes après.

`window.nimbusAds` (DevTools de la WebView) compte ce qui a été retiré et sauté ;
`https://www.youtube.com/tv?nimbus-filter=off` charge YouTube avec ses pubs, pour comparer.

```bash
cd android-tv
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :youtube:assembleDebug
adb install -r youtube/build/outputs/apk/debug/youtube-debug.apk
```

### Console (jeux rétro) pour la même box

`android-tv/console/` est l'appli « Console » (`fr.spookiss.nimbus.console`) : elle range les jeux du dossier
`Console/` du téléphone, un écran par console à la manière de son propre menu (la Wii ses chaînes, la PlayStation
ses cartes mémoire, la PSP son menu en croix, la DS le menu HOME de la 3DS, la GameCube ses mini-disques ; les portables
leur écran entre la croix et les boutons ; les consoles qui n'avaient pas de menu à la façon de leurs rééditions
Mini, ou d'après leurs cartouches), avec un carrousel de consoles en haut pour passer de l'une à l'autre, et lance
chaque jeu dans son émulateur. Les images viennent de
[libretro-thumbnails](https://github.com/libretro-thumbnails) (la collection de RetroArch, sur GitHub) : pour chaque
jeu sans jaquette, la Console cherche le titre le plus proche dans l'index de sa console (même région d'abord, puis
France, Europe, USA ; démos et prototypes en dernier) et enregistre la jaquette dans `Console/covers/` et une capture
dans `Console/captures/`, sous le nom du fichier du jeu. Une image qu'on y met soi-même (`.png`, `.jpg`, `.webp`, ou
une image du même nom à côté du jeu) est gardée. Un jeu absent de la collection (homebrew récent, arcade) reçoit une
image tirée de son titre (un personnage en pixels, aux couleurs de la console) et n'est recherché à nouveau qu'au bout
de deux semaines.

L'accueil lit les jeux par `content://fr.spookiss.nimbus.console.library/games` (réservé aux applis signées avec la
même clé, permission `fr.spookiss.nimbus.console.LIBRARY`) : titre, console, jaquette, capture, dernière partie, du
plus récemment joué au plus ancien. Le bouton d'un jeu sur l'accueil le lance directement, sans passer par la Console :
action `fr.spookiss.nimbus.console.PLAY` vers `fr.spookiss.nimbus.console/.PlayActivity`, extra `path` (même
permission) ; en quittant le jeu, on revient à l'accueil.

Un sous-dossier par console, créés au premier lancement avec un `LISEZ-MOI.txt` :

| Dossier | Console | Émulateur (cœur RetroArch) |
|---|---|---|
| `nes`, `snes`, `n64` | NES, Super Nintendo, Nintendo 64 | RetroArch (FCEUmm, Snes9x, Mupen64Plus-Next) |
| `gb`, `gbc`, `gba` | Game Boy, Game Boy Color, Game Boy Advance | RetroArch (Gambatte, mGBA) |
| `md`, `sms`, `gg` | Mega Drive, Master System, Game Gear | RetroArch (Genesis Plus GX) |
| `psx`, `pce`, `a2600` | PlayStation, PC Engine, Atari 2600 | RetroArch (PCSX ReARMed, Geargrafx, Stella) |
| `dc`, `saturn`, `arcade` | Dreamcast, Saturn, arcade | RetroArch (Flycast, Beetle Saturn, FinalBurn Neo) |
| `nds`, `3ds` | Nintendo DS, Nintendo 3DS | DraStic, Azahar |
| `gc`, `wii` | GameCube, Wii | Dolphin |
| `psp`, `ps2` | PSP, PlayStation 2 | PPSSPP, ARMSX2 |

Les cœurs sont ceux que propose RetroArch du Play Store (il n'a ni SwanStation, ni Beetle PCE Fast, ni Stella 2014,
ni cœur PS2). Un BIOS, à tirer de sa propre console, est nécessaire pour la PlayStation 2 (ARMSX2 le demande au
premier lancement), la Saturn et les CD de PC Engine (dans `Android/media/com.retroarch/RetroArch/system/`).

Les émulateurs viennent du Play Store : dans l'onglet « Émulateurs », OK ouvre la fiche, il reste à appuyer sur
Installer. Les cœurs RetroArch se téléchargent dans RetroArch : Charger un cœur → Télécharger un cœur. RetroArch du
Play Store n'a aucun accès aux fichiers : la Console lui passe le jeu en `content://` avec un droit de lecture sur son
dossier (il faut RetroArch 1.22 ou plus récent) ; une version de RetroArch qui lit les fichiers reçoit le chemin.
Relancer le jeu qui tourne encore dans son émulateur (quitté par le bouton Steam) le reprend où il en était, depuis
la Console comme depuis l'accueil ; un autre jeu redémarre l'émulateur. Dans la Console, ce jeu a le premier onglet du
carrousel, « En cours », ouvert d'office : sa capture d'écran sur toute la largeur (en pixels nets pour les consoles
8 et 16 bits ; à défaut sa jaquette floutée), sa jaquette, l'émulateur et l'heure de lancement, et deux boutons :
Reprendre, ou Fermer le jeu, qui arrête son émulateur par nimbus-steampad ou, à défaut, nimbus-panel (`stop <paquet>`
sur 47807). Y le ferme aussi de n'importe où, comme A maintenu sur le jeu
dans l'écran de sa console (OK sur une télécommande). Avec le Steam Controller, Retour n'arrive jamais à Dolphin (« Long press Back to exit emulation ») :
aucun bouton n'envoie la touche Retour d'Android (B est `BUTTON_B`, que Dolphin prend pour le B du jeu, Vue est
`BUTTON_SELECT`), d'où ce bouton Fermer. Testé avec RetroArch 1.22.2 (NES, Game Boy,
Game Boy Color) et Dolphin (GameCube, Wii, image étendue sur l'encoche de la caméra) ; les autres consoles et DraStic, PPSSPP, Dolphin,
ARMSX2 et Azahar ne sont pas encore testés avec un jeu.

Manette : croix ou stick pour se déplacer, A ou Start pour OK, B pour Retour (une chaîne Wii ouverte se ferme, puis
le carrousel des consoles prend la main, puis on quitte), L1 et R1 pour la console précédente ou suivante, Y pour
fermer le jeu en cours. Dans RetroArch, les commandes tactiles sont coupées (l'écran du téléphone n'est pas touché sur
la box), comme l'animation d'ouverture, et le joueur 1 a A sur A et B sur B (au lieu des positions Nintendo), menus compris.

#### Steam Controller (modèle 2026, récepteur « Puck »)

Sans Steam, le Steam Controller reste en « mode bureau » : le téléphone n'y voit qu'un clavier et une souris
(A = Entrée, B = Échap, croix = flèches ; X, Y, gâchettes hautes et sticks n'envoient rien). `android-tv/console/steampad/`
contient un petit service qui fait ce que fait le pilote de SDL : il lit la manette sur le récepteur USB, coupe le
mode bureau et la présente à Android comme une vraie manette (disposition Xbox, deux sticks, gâchettes analogiques).
Le bouton Steam ramène à l'accueil depuis n'importe quelle appli ; le bouton « … » ouvre le menu de RetroArch en jeu.
Les pavés tactiles sont aussi deux axes de la manette (le doigt donne la position, le droit d'abord) : dans Dolphin,
ils déplacent le pointeur de la Wiimote (A, B sur RT, 1 et 2 sur X et Y, −/+ sur Vue et Menu, Home sur « … »,
Nunchuk sur le stick gauche, LB et LT).
Comme le service qui éteint l'écran, il tourne avec les droits du débogage : on l'installe depuis l'ordinateur,
téléphone joignable en adb, et l'accueil le relance seul après un redémarrage.

```bash
android-tv/console/steampad/install.sh 192.168.1.122:5555
```

Son journal est dans `/data/local/tmp/nimbus-steampad.log` (« manette 1 connectée »). S'il est arrêté, débrancher et
rebrancher le récepteur rend le mode bureau.

Le service écoute aussi `127.0.0.1:47808` (une ligne, une réponse) : `status`, `pad` ou `desktop`, qui répond
`pad <n>` ou `desktop <n>` (n : manettes connectées). `desktop` rend à la manette son clavier et sa souris (pavé
droit = souris), `pad` la reprend ; le service démarre en mode manette. Le bouton manette du Centre de contrôle de
l'accueil s'en sert. À la main : `adb shell "echo desktop | nc -w 3 127.0.0.1 47808"`. La Console y envoie aussi
`stop <émulateur>` avant chaque jeu GameCube ou Wii (Dolphin ignore les lancements tant qu'un jeu quitté par
le bouton Steam traîne en arrière-plan, et seul le shell peut l'arrêter ; le service n'arrête que les émulateurs) et
pour son bouton Fermer, et `playing <émulateur>` (`yes` ou `no` : l'émulateur a-t-il encore un jeu à l'écran de sa
tâche) pour savoir quoi reprendre.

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

### Photos (les photos et vidéos du téléphone) pour la même box

`android-tv/photos/` est l'appli « Photos » (`fr.spookiss.nimbus.photos`) : les photos et les vidéos du téléphone sur
la TV, dans la langue de l'accueil (nuit, verre givré, Figtree et Bricolage). Son logo est un éventail de six tirages
translucides dont les couleurs se mélangent là où ils se recouvrent : la marque de la box, pas celle d'un fabricant.
Elle ne fait que lire (aucune écriture, aucune suppression) et n'a pas la permission Internet : rien ne sort du
téléphone. Les images du dossier `Console/` (jaquettes et captures des jeux) n'y figurent pas.

- **Photothèque** : les mois, du plus récent au plus ancien, rangés par année, chacun comme un tirage (une grande
  photo, deux petites). OK ouvre le mois : une planche contact où les jours se suivent, chacun avec son nom au-dessus
  de sa première photo (« Aujourd'hui », « Hier », « Mardi 9 décembre »).
- **Albums** : les dossiers du téléphone (Appareil photo d'abord, puis Captures d'écran, Téléchargements, WhatsApp…),
  même planche une fois ouverts.
- **Une photo en grand** : gauche et droite passent à la précédente ou à la suivante, OK (ou bas) montre la date,
  l'heure, le dossier, le fichier, la taille et les réglages de l'appareil photo ; Retour ferme les infos, puis la photo.
- **Vidéos** : elles jouent dès qu'on les ouvre (4K comprise) ; OK met en pause et montre les infos, avance et recul
  rapides (ou L1/R1) sautent de 10 secondes.
- **Diaporama** : Lecture (Start sur la manette) depuis un mois, un album ou une photo lance le diaporama à partir de
  là ; la pastille « Diaporama » en haut de l'accueil des photos mélange les photos de l'appareil photo (s'il y en a
  moins de 20 : toutes les photos sauf les captures d'écran). Fondu enchaîné et lent travelling, les photos en
  hauteur entières sur un flou d'elles-mêmes, la date et l'heure en bas. OK met en pause, gauche et droite changent
  de photo, Retour revient où l'on était.

Télécommande et manette : flèches (croix ou stick), OK (A), Retour (B), Lecture (Start), L1/R1 ou avance/recul rapides
pour sauter une année (mois), un jour (planche) ou 10 secondes (vidéo), Y ou Infos pour le panneau d'infos. Sur la
première rangée, Haut mène aux onglets ; Retour revient au début, puis quitte.

Pour un écran de veille plus tard, ce diaporama mélangé s'ouvre directement :
`adb shell am start -a fr.spookiss.nimbus.photos.SLIDESHOW` (Retour quitte alors l'appli).

Au premier lancement, Photos demande l'accès aux photos et vidéos (Android 13 : `READ_MEDIA_IMAGES` et
`READ_MEDIA_VIDEO`). Sur le S20 FE, la fenêtre d'Android garde les flèches sur son cadre (seule la touche Tab d'un
clavier atteint ses boutons) : Retour la ferme, et « Passer par les réglages » ouvre la page de l'appli, qui se
pilote aux flèches (Autorisations, Photos et vidéos, Autoriser) ; au retour, la photothèque s'affiche. Ou d'un coup,
à l'installation :

```bash
cd android-tv
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :photos:assembleDebug
adb install -r photos/build/outputs/apk/debug/photos-debug.apk
adb shell pm grant fr.spookiss.nimbus.photos android.permission.READ_MEDIA_IMAGES
adb shell pm grant fr.spookiss.nimbus.photos android.permission.READ_MEDIA_VIDEO
```

Comment ça marche : `Library` lit MediaStore (quelques colonnes par élément, une seule requête) et ne donne à la page
que ce qu'elle montre (les mois et albums, les jours d'un ensemble, puis les photos par pages de 180) ; `Media` répond
aux adresses `https://photos.invalid/…` de la page depuis le stockage du téléphone : vignettes du cache d'Android
(`/thumb`), photos décodées à la taille de l'écran, HEIC compris (`/full`), vidéos par plages d'octets (`/video`). Seules
les rangées proches de l'écran existent dans la page, ce qui tient pour des dizaines de milliers de photos. De
nouvelles photos (appareil photo, copie depuis l'ordinateur) apparaissent d'elles-mêmes.
