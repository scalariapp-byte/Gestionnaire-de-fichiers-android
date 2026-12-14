package com.scalari.fichiers

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.scalari.fichiers.data.OneDrive

/**
 * Reçoit le retour de la page de connexion Microsoft (com.scalari.fichiers://onedrive-auth?code=…),
 * transmet le code à [OneDrive], puis ramène l'écran des photos au premier plan.
 */
class OneDriveAuthActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.data?.let { OneDrive.handleRedirect(this, it) }
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }
}
