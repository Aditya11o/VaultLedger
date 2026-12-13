package com.example.firebase

import android.content.Context
import com.example.R
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Resolves the configured Firestore database for VaultLedger.
 * Targets the Spark Standard `(default)` database by default so no legacy named database
 * identifier from previous environments is ever referenced.
 */
object FirestoreProvider {

    const val DEFAULT_DATABASE_ID = "(default)"

    fun getInstance(context: Context): FirebaseFirestore {
        val configuredId = runCatching {
            context.getString(R.string.firestore_database_id).trim()
        }.getOrDefault(DEFAULT_DATABASE_ID)

        return if (configuredId.isBlank() || configuredId == DEFAULT_DATABASE_ID) {
            FirebaseFirestore.getInstance()
        } else {
            FirebaseFirestore.getInstance(configuredId)
        }
    }
}
