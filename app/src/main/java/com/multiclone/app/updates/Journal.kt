package com.multiclone.app.updates

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.multiclone.app.domain.Step
import java.util.UUID

internal data class Tx(val id: String, val pkg: String, val phase: Step, val keep: Boolean,
                       val session: Int, val ack: Int, val created: Long, val local: Boolean)

internal class Journal(ctx: Context) : SQLiteOpenHelper(ctx, "updates.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE journal(
            id TEXT PRIMARY KEY, pkg TEXT NOT NULL, phase TEXT NOT NULL, keep INTEGER NOT NULL,
            session INTEGER NOT NULL DEFAULT -1, ack INTEGER NOT NULL DEFAULT 0,
            created INTEGER NOT NULL, local INTEGER NOT NULL)""")
        db.execSQL("CREATE INDEX byPackage ON journal(pkg,created)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("Unsupported journal format: $oldVersion to $newVersion")

    fun begin(pkg: String, keep: Boolean, local: Boolean): String {
        val id = UUID.randomUUID().toString()
        writableDatabase.insertOrThrow("journal", null, ContentValues().apply {
            put("id",id)
            put("pkg",pkg)
            put("keep",keep)
            put("local",local)
            put("created",System.currentTimeMillis())
            put("phase",Step.IDLE.name)
        })
        return id
    }

    fun move(id: String, phase: Step, session: Int? = null) {
        check(writableDatabase.update("journal", ContentValues().apply {
            put("phase",phase.name)
            if (session != null) put("session",session)
        }, "id=?", arrayOf(id)) == 1)
    }

    fun acknowledge(id: String, session: Int, ok: Boolean) {
        writableDatabase.update("journal", ContentValues().apply { put("ack", if (ok) 1 else -1) },
            "id=? AND session=? AND phase='INSTALLING' AND ack=0", arrayOf(id,session.toString()))
    }

    private fun query(where: String, vararg args: String) = readableDatabase.rawQuery(
        "SELECT id,pkg,phase,keep,session,ack,created,local FROM journal WHERE $where ORDER BY created DESC",args
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Tx(cursor.getString(0), cursor.getString(1), Step.valueOf(cursor.getString(2)),
                cursor.getInt(3)==1, cursor.getInt(4),cursor.getInt(5),cursor.getLong(6),cursor.getInt(7)==1))
        }
    }
    fun get(id: String) = query("id=?",id).single()
    fun active() = query("phase NOT IN ('VERIFIED','ROLLED_BACK')")
    fun history(pkg: String) = query("pkg=? AND phase IN ('VERIFIED','ROLLED_BACK')",pkg)
    companion object {
        fun open(ctx: Context): Journal =
            (ctx.applicationContext as com.multiclone.app.MultiCloneApplication).updates
    }
}
