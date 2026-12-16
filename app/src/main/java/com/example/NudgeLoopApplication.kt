package com.example

import android.app.Application
import com.example.alarm.NotificationToneManager
import com.example.data.ReminderRepository
import com.example.data.cloud.FirestoreRepository
import com.example.data.local.AppModeDataStore
import com.example.data.local.LocalRoomRepository
import com.example.data.local.NudgeDatabase
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class NudgeLoopApplication : Application() {

    val database: NudgeDatabase by lazy { NudgeDatabase.getInstance(this) }
    val modeDataStore: AppModeDataStore by lazy { AppModeDataStore(this) }
    val localRepo: LocalRoomRepository by lazy { LocalRoomRepository(database) }

    val isFirebaseAvailable: Boolean
        get() = FirebaseApp.getApps(this).isNotEmpty()

    val firestore: FirebaseFirestore? by lazy {
        if (isFirebaseAvailable) {
            FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
        } else {
            null
        }
    }

    val cloudRepo: FirestoreRepository? by lazy { firestore?.let { FirestoreRepository(it) } }
    val toneManager: NotificationToneManager by lazy { NotificationToneManager(this) }

    override fun onCreate() {
        super.onCreate()
        toneManager.ensureBaseChannels()
    }

    fun repositoryForActiveSession(): ReminderRepository {
        val uid = if (isFirebaseAvailable) Firebase.auth.currentUser?.uid else null
        return ReminderRepository(
            userId = uid,
            localRepo = localRepo,
            cloudRepo = cloudRepo
        )
    }

    fun repositoryForUser(userId: String?): ReminderRepository {
        return ReminderRepository(
            userId = userId,
            localRepo = localRepo,
            cloudRepo = cloudRepo
        )
    }
}
