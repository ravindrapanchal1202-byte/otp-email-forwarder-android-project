package com.smsforwarder.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

// Hardware-backed AES-256-GCM EncryptedSharedPreferences with fail-closed behavior:
// if Android Keystore fails, credential writes are refused rather than downgrading to plaintext XML.