package io.github.ndev.spotsight.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.ndev.spotsight.core.Json
import io.github.ndev.spotsight.core.things.Guess

/** Something kept: what it was called, what else it could have been, when, and (loaded separately) its picture. */
class KeptRow(val id: Long, val time: Long, val name: String, val detail: String, val group: String, val guesses: List<Guess>)

/** What the user chose to keep, on the phone only. Nothing is saved unless they tap Keep. */
class Db(context: Context) : SQLiteOpenHelper(context, "spotsight.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE kept (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, name TEXT, detail TEXT, grp TEXT, guesses TEXT, picture BLOB)")
        db.execSQL("CREATE INDEX kept_time ON kept(time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun keep(name: String, detail: String, group: String, guesses: List<Guess>, picture: ByteArray, time: Long = System.currentTimeMillis()): Long {
        val v = ContentValues()
        v.put("time", time)
        v.put("name", name)
        v.put("detail", detail)
        v.put("grp", group)
        v.put("guesses", Json.write(guesses.map { mapOf("n" to it.name, "p" to it.p, "d" to it.detail) }))
        v.put("picture", picture)
        return writableDatabase.insert("kept", null, v)
    }

    private fun row(c: Cursor) = KeptRow(
        c.getLong(0), c.getLong(1), c.getString(2) ?: "", c.getString(3) ?: "", c.getString(4) ?: "",
        runCatching {
            (Json.parse(c.getString(5)) as List<*>).map { it as Map<*, *> }.map { Guess(it["n"] as String, it["p"] as Double, it["d"] as? String) }
        }.getOrDefault(emptyList()),
    )

    /** Everything kept, most recent first. */
    fun kept(): List<KeptRow> =
        readableDatabase.rawQuery("SELECT id, time, name, detail, grp, guesses FROM kept ORDER BY time DESC, id DESC", null).use { c ->
            val out = ArrayList<KeptRow>()
            while (c.moveToNext()) out.add(row(c))
            out
        }

    fun picture(id: Long): ByteArray? =
        readableDatabase.rawQuery("SELECT picture FROM kept WHERE id = ?", arrayOf(id.toString())).use { c -> if (c.moveToFirst()) c.getBlob(0) else null }

    fun delete(id: Long) {
        writableDatabase.delete("kept", "id = ?", arrayOf(id.toString()))
    }

    fun clear() {
        writableDatabase.delete("kept", null, null)
    }
}
