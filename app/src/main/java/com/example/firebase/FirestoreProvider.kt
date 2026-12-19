package com.example.firebase

import android.content.Context
import com.example.R
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Resolves the provisioned Cloud Firestore database for VaultLedger using
 * `R.string.firestore_database_id` from `firebase_applet_config.xml`.
 */
object FirestoreProvider {

    fun getInstance(context: Context): FirebaseFirestore {
        val databaseId = context.getString(R.string.firestore_database_id).trim()
        require(databaseId.isNotBlank()) {
            "Missing firestore_database_id in firebase_applet_config.xml."
        }
        return FirebaseFirestore.getInstance(databaseId)
    }
}
