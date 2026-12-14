package com.scalari.fichiers.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val HELP = listOf(
    "Sélectionner" to "Appui long sur un fichier. Ensuite, un toucher ajoute ou retire ; un appui long sur un autre fichier sélectionne toute la plage entre les deux.",
    "Glisser-déposer" to "Sélectionnez, puis appui long sur un fichier sélectionné et glissez-le sur un dossier : Déplacer ou Copier.",
    "Affichage" to "Le bouton à côté de la loupe passe de Liste à Grille puis Galerie (grandes vignettes). Réglages → Liste compacte pour voir plus de lignes.",
    "Rechercher" to "Loupe, puis « Nom et contenu » pour chercher un mot à l'intérieur des documents (Word, Excel, PDF, texte…).",
    "Copies" to "Les copies passent l'une après l'autre ; pendant une copie : vitesse, temps restant, Pause / Reprendre.",
    "Archives" to "Touchez un ZIP, 7z ou RAR pour l'extraire ; « Mot de passe… » pour une archive protégée. Plus → Compresser : mot de passe facultatif (AES-256).",
    "Documents" to "PDF, Word, Excel, PowerPoint, OpenDocument, RTF, EPUB s'ouvrent dans l'appli. Menu ⋮ : mode nuit, taille du texte, imprimer / enregistrer en PDF, statistiques.",
    "PDF" to "Icône stylo : annoter, surligner, écrire, signer (2 doigts pour défiler). Menu ⋮ : remplir le formulaire. PDF protégés : mot de passe demandé.",
    "Partager" to "Sélection → Plus → Envoyer vers… : Bluetooth, e-mail (les gros envois sont compressés), Wi-Fi par QR code, Drive, OneDrive, Dropbox. Les photos partagées perdent leur position GPS.",
    "Transfert Wi-Fi" to "Les deux appareils sur le même Wi-Fi. L'autre scanne le QR code : il télécharge vos fichiers ou vous en envoie (Téléchargements/Reçus).",
    "Carte SD et clé USB" to "Accueil → icône ⇅ sur la ligne de la carte SD : déplace les photos de l'appareil photo. Menu ⋮ de l'explorateur → Éjecter.",
    "APK" to "Avant d'installer un APK, l'appli vérifie sa signature et ses permissions sensibles.",
    "Coffre-fort" to "Fichiers chiffrés, visibles seulement après le code ou l'empreinte.",
    "Cloud" to "Accueil → Cloud : « Importer » copie des fichiers de Drive (ou autre) dans Téléchargements. Dans un dossier, menu ⋮ → « Importer ici ».",
    "Photos OneDrive" to "Accueil → Cloud → Photos OneDrive : connectez votre compte Microsoft pour voir toutes vos photos OneDrive, classées par mois. Touchez une photo pour l'agrandir ; appui long pour en sélectionner plusieurs et les enregistrer dans Images/OneDrive. Accès en lecture seule.",
    "Plantage" to "Si l'appli s'arrête, elle propose au lancement suivant d'envoyer le rapport (avec votre accord).",
)

@Composable
fun HelpDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 680.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text("Aide", style = MaterialTheme.typography.titleLarge)
                LazyColumn(Modifier.weight(1f, fill = false).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(HELP) { (t, d) ->
                        Column {
                            Text(t, fontWeight = FontWeight.SemiBold)
                            Text(d, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.padding(top = 4.dp)) { Text("Fermer") }
            }
        }
    }
}
