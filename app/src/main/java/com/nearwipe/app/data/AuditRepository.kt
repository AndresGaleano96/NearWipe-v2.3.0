package com.nearwipe.app.data

import android.content.Context
import kotlinx.coroutines.flow.Flow

/** Repositorio de auditoría: fuente única para el historial de borrados. */
class AuditRepository(context: Context) {

    private val dao = AuditDatabase.get(context).dao()

    val logs: Flow<List<AuditLog>> = dao.observe()

    suspend fun log(address: String, message: String) {
        dao.insert(AuditLog(address = address, message = message))
    }
}
