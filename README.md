<h1 align="center">Mes fichiers</h1>

<p align="center">Un gestionnaire de fichiers complet, où tout reste sur ton téléphone.</p>

<p align="center">
<a href="https://github.com/scalariapp-byte/Gestionnaire-de-fichiers-android/releases/latest"><img src="docs/readme/bouton-android.svg" width="440" alt="Télécharger pour Android"></a>
</p>

<p align="center"><sub>Gratuit · Android 8 ou plus · Sans compte · Hors ligne</sub></p>

<p align="center">
<a href="https://discord.gg/JAg7dEp3c"><img src="docs/readme/bouton-discord.svg" width="440" alt="Rejoindre le Discord"></a>
</p>

<br>

<p align="center">
<img src="docs/readme/accueil.webp" width="820" alt="Explorateur, accueil et analyse du stockage">
</p>

<h3 align="center">Trouver et faire de la place</h3>

<p align="center">Recherche par nom et dans le contenu des documents. L'analyse repère les gros fichiers, les doublons et les APK inutiles.</p>

<br>

<p align="center">
<img src="docs/readme/ranger.webp" width="820" alt="Sélection de fichiers et déplacement">
</p>

<h3 align="center">Ranger</h3>

<p align="center">Copie, déplace, renomme ou glisse-dépose, avec une corbeille pour revenir en arrière. Mémoire interne, carte SD et clé USB.</p>

<br>

<p align="center">
<img src="docs/readme/lire.webp" width="820" alt="Lecteur audio et lecteur vidéo">
</p>

<h3 align="center">Lire sans autre appli</h3>

<p align="center">PDF, Word, Excel, PowerPoint, EPUB, images, vidéos et musique. Les PDF s'annotent, se signent et se remplissent.</p>

<br>

<p align="center">
<img src="docs/readme/proteger.webp" width="820" alt="Coffre-fort à code et partage par QR code">
</p>

<h3 align="center">Protéger et partager</h3>

<p align="center">Un coffre-fort à code, des ZIP chiffrés, et l'envoi en Wi-Fi par QR code sans rien installer sur l'autre appareil.</p>

## Installer

<p align="center">
<a href="https://github.com/scalariapp-byte/Gestionnaire-de-fichiers-android/releases/latest"><img src="docs/readme/bouton-android.svg" width="440" alt="Télécharger pour Android"></a>
</p>

1. Ouvre [la dernière version](https://github.com/scalariapp-byte/Gestionnaire-de-fichiers-android/releases/latest) et choisis `…-arm64-v8a.apk` : il convient à presque tous les téléphones depuis 2017. S'il refuse de s'installer, prends `Gestionnaire-de-fichiers-vX.Y.Z.apk`.
2. Ouvre le fichier et autorise l'installation.
3. Au premier lancement, active **Accès à tous les fichiers**.

Les versions suivantes s'installent par-dessus.

## En savoir plus

<details>
<summary><b>Ce que ça fait, en bref</b></summary>
<br>

- **Ranger** : Copier, déplacer, renommer, glisser-déposer, corbeille, favoris. Mémoire interne, carte SD et clé USB.
- **Faire de la place** : Analyse du stockage : gros fichiers, doublons, APK inutiles, dossiers vides, restes d'applis désinstallées.
- **Trouver** : Recherche par nom et dans le contenu des documents, catégories, fichiers récents.
- **Lire** : PDF, Word, Excel, PowerPoint, OpenDocument, RTF, EPUB, images, vidéos et musique, hors ligne.
- **Modifier** : Éditeur de texte, annotation, signature et formulaires PDF.
- **Archiver** : ZIP avec ou sans mot de passe (AES-256), extraction ZIP et 7z.
- **Protéger** : Coffre-fort, photos partagées sans leur position GPS.
- **Transférer** : Envoi et réception en Wi-Fi par QR code, sans appli sur l'autre appareil. Google Drive, OneDrive et Dropbox par leurs applis.

Internet sert uniquement aux mises à jour (GitHub). Le transfert Wi-Fi reste sur ton réseau local.

</details>

<details>
<summary><b>Toutes les fonctions en détail</b></summary>
<br>

- **Navigation** : stockage interne, cartes SD et clés USB OTG ; fil d'Ariane cliquable ; retour arrière dossier par dossier ; position de défilement mémorisée.
- **Affichage** : liste ou grille, vignettes d'images et de vidéos, tri (nom naturel, taille, date, type ; croissant/décroissant ; dossiers en premier), fichiers cachés affichables.
- **Opérations** : multi-sélection, copier / couper / coller (avec progression en octets et annulation), renommer, supprimer, créer dossier / fichier, gestion des doublons (« nom (1).ext »).
- **Corbeille** : suppression réversible, restauration à l'emplacement d'origine, vidage.
- **Archives** : compression ZIP, extraction ZIP (protection zip-slip, noms non UTF-8).
- **Recherche** récursive par nom, résultats au fil de l'eau ; option « Nom et contenu » : cherche aussi le texte dans les documents (texte, Word, Excel, PowerPoint, OpenDocument, EPUB, RTF, formats 97-2003, PDF sur Android 15+), sans tenir compte des majuscules ni des accents.
- **Catégories** (via MediaStore) : images, vidéos, audio, documents, archives, APK, gros fichiers (> 50 Mo), récents (30 jours).
- **Accueil** : espace utilisé par volume, raccourcis (Téléchargements, DCIM…), favoris, fichiers récents.
- **Visionneuse d'images** intégrée : balayage entre les images du dossier, zoom au pincement et double-tap ; GIF et WebP animés, HEIC (Android 9+) ; effacement de la position GPS d'une photo.
- **Glisser-déposer** : sélectionne des éléments, appuie longuement sur l'un d'eux puis glisse-le sur un dossier (déplacer ou copier). La liste défile seule près des bords.
- **Confidentialité** : les photos partagées perdent leur position GPS (copie temporaire, l'original reste intact ; désactivable dans les paramètres).
- **Visionneuse de documents** intégrée, hors ligne : PDF (pages rendues par le système, zoom au pincement et double-tap), Word (.docx, .doc), Excel (.xlsx, .xls), PowerPoint (.pptx, .ppt), OpenDocument (.odt, .ods, .odp), RTF et livres EPUB (chapitres, sommaire). Recherche dans le texte. PDF protégés par mot de passe, annotation des PDF (stylo, surligneur, texte, signature à main levée) et remplissage des formulaires, enregistrés en copie ou dans le fichier d'origine (PdfBox-Android). Les documents du coffre s'ouvrent aussi sans passer par une application tierce.
- **Éditeur de texte** intégré (txt, md, json, code…) avec enregistrement atomique.
- **Transfert Wi-Fi par QR code** : l'autre téléphone (ou un PC), sur le même Wi-Fi, scanne le code et télécharge les fichiers choisis (dossiers en ZIP) ou en envoie (reçus dans Téléchargements/Reçus), sans installer d'appli. Adresse secrète, réseau local uniquement, arrêt à la fermeture.
- **Clouds** : Google Drive, et OneDrive / Dropbox s'ils sont installés (ligne discrète à l'accueil, « Envoyer vers… » dans la sélection), via leurs applis.
- **Ajouts de la v1.27** : sélection d'une plage (appui long), vues Galerie et Liste compacte, dossiers récents ; copies en file d'attente avec pause, vitesse et temps restant ; ZIP protégés AES-256 et extraction ZIP/7z avec mot de passe ; documents : mode nuit, taille du texte, impression / PDF, statistiques ; photos interne ⇄ carte SD ; contrôle des APK (signature, permissions) ; envoi Bluetooth et e-mail (compression auto) ; éjection ; rapport de plantage ; aide intégrée.
- **Partage**, **ouvrir avec…**, installation d'APK, **propriétés** (taille récursive, nombre de fichiers, droits).
- Thème clair / sombre / système, couleurs dynamiques (Android 12+).

</details>

<details>
<summary><b>Autorisations demandées</b></summary>
<br>

- Android 11+ : « Accès à tous les fichiers » (`MANAGE_EXTERNAL_STORAGE`), seul moyen pour un gestionnaire de fichiers de lire et écrire partout. Sur le Play Store, cette autorisation exige une déclaration (catégorie « gestionnaire de fichiers » acceptée).
- Android 8–10 : lecture/écriture du stockage.
- `REQUEST_INSTALL_PACKAGES` : installer des APK depuis l'application.

</details>

<details>
<summary><b>Limites connues</b></summary>
<br>

- Visionneuse de documents : texte remis en page pour l'écran du téléphone. Word applique les styles du document (couleurs, gras, retraits, espacements, fonds, police avec ou sans empattement, tableaux avec ou sans bordures) ; Excel reprend largeurs de colonnes, couleurs de texte et de fond, alignements (couleurs de thème non lues) ; OpenDocument conserve titres, styles de texte, listes, tableaux et images ; PowerPoint affiche textes et images diapositive par diapositive ; les formats 97-2003 (.doc, .xls, .ppt) n'affichent que le texte et les valeurs. Formules : valeur enregistrée dans le fichier, sans recalcul. Word/Excel/PowerPoint protégés par mot de passe non pris en charge (« Ouvrir avec… » reste disponible). Un PDF protégé annoté est enregistré en copie sans mot de passe.
- Pas de FTP/SMB, pas d'accès root. Les clouds passent par leurs applis (Drive, OneDrive, Dropbox).
- Recherche dans le contenu des PDF : Android 15 ou plus récent (API système d'extraction du texte).
- `Android/data` et `Android/obb` restent inaccessibles sur Android 11+ (restriction système).

</details>

<details>
<summary><b>Développement</b></summary>
<br>

Kotlin, Jetpack Compose et Material 3. JDK 17 et Android SDK (plateforme 35).

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/
./gradlew assembleRelease      # version finale, allégée
```

Chaque push est compilé par GitHub Actions. Un tag `v*` publie une version signée ; sans la clé, l'APK est signé pour les tests.

</details>

## Licence

Usage personnel gratuit. © 2026 MyBlackWhite, tous droits réservés.
Police Inter sous [licence OFL](LICENSE-Inter-OFL.txt).

---

<p align="center">
Fait par <b>MyBlackWhite</b> · <a href="https://scalariapp-byte.github.io/">Site</a> · <a href="https://scalariapp-byte.github.io/applis.html">Toutes les applis</a>
</p>
