# Gestionnaire de fichiers — Android

Application Android native (Kotlin, Jetpack Compose, Material 3). Internet sert aux mises à jour (GitHub) et, si vous connectez votre compte, aux photos OneDrive ; vos fichiers ne quittent pas l'appareil.

## Fonctions

- **Navigation** : stockage interne, cartes SD et clés USB OTG ; fil d'Ariane cliquable ; retour arrière dossier par dossier ; position de défilement mémorisée.
- **Affichage** : liste ou grille, vignettes d'images et de vidéos, tri (nom naturel, taille, date, type ; croissant/décroissant ; dossiers en premier), fichiers cachés affichables.
- **Opérations** : multi-sélection, copier / couper / coller (avec progression en octets et annulation), renommer, supprimer, créer dossier / fichier, gestion des doublons (« nom (1).ext »).
- **Corbeille** : suppression réversible, restauration à l'emplacement d'origine, vidage.
- **Archives** : compression ZIP, extraction ZIP (protection zip-slip, noms non UTF-8).
- **Recherche** récursive par nom, résultats au fil de l'eau ; option « Nom et contenu » : cherche aussi le texte dans les documents (texte, Word, Excel, PowerPoint, OpenDocument, EPUB, RTF, formats 97-2003, PDF sur Android 15+), sans tenir compte des majuscules ni des accents.
- **Catégories** (via MediaStore) : images, vidéos, audio, documents, archives, APK, gros fichiers (> 50 Mo), récents (30 jours).
- **Accueil** : espace utilisé par volume, raccourcis (Téléchargements, DCIM…), favoris, fichiers récents.
- **Visionneuse d'images** intégrée : balayage entre les images du dossier, zoom au pincement et double-tap ; GIF et WebP animés, HEIC (Android 9+) ; effacement de la position GPS d'une photo.
- **Glisser-déposer** : sélectionnez des éléments, appui long sur l'un d'eux puis glissez-le sur un dossier (déplacer ou copier). La liste défile seule près des bords.
- **Confidentialité** : les photos partagées perdent leur position GPS (copie temporaire, l'original reste intact ; désactivable dans les paramètres).
- **Visionneuse de documents** intégrée, hors ligne : PDF (pages rendues par le système, zoom au pincement et double-tap), Word (.docx, .doc), Excel (.xlsx, .xls), PowerPoint (.pptx, .ppt), OpenDocument (.odt, .ods, .odp), RTF et livres EPUB (chapitres, sommaire). Recherche dans le texte. PDF protégés par mot de passe, annotation des PDF (stylo, surligneur, texte, signature à main levée) et remplissage des formulaires, enregistrés en copie ou dans le fichier d'origine (PdfBox-Android). Les documents du coffre s'ouvrent aussi sans passer par une application tierce.
- **Éditeur de texte** intégré (txt, md, json, code…) avec enregistrement atomique.
- **Transfert Wi-Fi par QR code** : l'autre téléphone (ou un PC), sur le même Wi-Fi, scanne le code et télécharge les fichiers choisis (dossiers en ZIP) ou en envoie (reçus dans Téléchargements/Reçus), sans installer d'appli. Adresse secrète, réseau local uniquement, arrêt à la fermeture.
- **Clouds** : Google Drive, et OneDrive / Dropbox s'ils sont installés (ligne discrète à l'accueil, « Envoyer vers… » dans la sélection), via leurs applis.
- **Photos OneDrive** (v1.29) : toutes les photos du OneDrive affichées dans l'appli (Accueil → Cloud → Photos OneDrive), classées par mois, vignettes en cache, visionneuse avec zoom, partage et enregistrement dans `Images/OneDrive` (une ou plusieurs à la fois). Connexion Microsoft en lecture seule (OAuth + PKCE, Microsoft Graph `Files.Read`) ; après le premier parcours, seules les modifications sont rechargées.
- **v1.27** : sélection d'une plage (appui long), vues Galerie et Liste compacte, dossiers récents ; copies en file d'attente avec pause, vitesse et temps restant ; ZIP protégés AES-256 et extraction ZIP/7z avec mot de passe ; documents : mode nuit, taille du texte, impression / PDF, statistiques ; photos interne ⇄ carte SD ; contrôle des APK (signature, permissions) ; envoi Bluetooth et e-mail (compression auto) ; éjection ; rapport de plantage ; aide intégrée.
- **Partage**, **ouvrir avec…**, installation d'APK, **propriétés** (taille récursive, nombre de fichiers, droits).
- Thème clair / sombre / système, couleurs dynamiques (Android 12+).

## Compiler

Prérequis : JDK 17, Android SDK (plateforme 35).

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # APK minifié, signé avec la clé de debug
```

Chaque push déclenche GitHub Actions (`.github/workflows/android.yml`), qui publie les APK en artefact `fichiers-apk`.

## Photos OneDrive : identifiant Microsoft

Microsoft exige que l'appli soit déclarée (gratuit) : sur portal.azure.com → « Inscriptions d'applications » → « Nouvelle inscription », comptes Microsoft personnels, URI de redirection « Client public/natif (mobile et bureau) » = `com.scalari.fichiers://onedrive-auth`. L'« ID d'application (client) » obtenu peut être :

- saisi une fois dans l'appli (Accueil → Photos OneDrive) ;
- ou intégré au build : variable de dépôt GitHub `ONEDRIVE_CLIENT_ID` (Settings → Secrets and variables → Actions → Variables), ou `./gradlew assembleDebug -PonedriveClientId=…`.

## Autorisations

- Android 11+ : « Accès à tous les fichiers » (`MANAGE_EXTERNAL_STORAGE`), seul moyen pour un gestionnaire de fichiers de lire et écrire partout. Sur le Play Store, cette autorisation exige une déclaration (catégorie « gestionnaire de fichiers » acceptée).
- Android 8–10 : lecture/écriture du stockage.
- `REQUEST_INSTALL_PACKAGES` : installer des APK depuis l'application.

## Limites connues

- Visionneuse de documents : texte remis en page pour l'écran du téléphone. Word applique les styles du document (couleurs, gras, retraits, espacements, fonds, police avec ou sans empattement, tableaux avec ou sans bordures) ; Excel reprend largeurs de colonnes, couleurs de texte et de fond, alignements (couleurs de thème non lues) ; OpenDocument conserve titres, styles de texte, listes, tableaux et images ; PowerPoint affiche textes et images diapositive par diapositive ; les formats 97-2003 (.doc, .xls, .ppt) n'affichent que le texte et les valeurs. Formules : valeur enregistrée dans le fichier, sans recalcul. Word/Excel/PowerPoint protégés par mot de passe non pris en charge (« Ouvrir avec… » reste disponible). Un PDF protégé annoté est enregistré en copie sans mot de passe.

- Pas de FTP/SMB, pas d'accès root. Les clouds passent par leurs applis (Drive, OneDrive, Dropbox).
- Recherche dans le contenu des PDF : Android 15 ou plus récent (API système d'extraction du texte).
- `Android/data` et `Android/obb` restent inaccessibles sur Android 11+ (restriction système).
- L'APK release est signé avec la clé de debug : à remplacer avant toute publication.
