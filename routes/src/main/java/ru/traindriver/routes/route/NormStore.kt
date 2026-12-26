package ru.traindriver.routes.route

import android.content.Context
import java.io.File

/** Нормы электроэнергии, которые машинист загрузил сам, когда они поменялись. */
object NormStore {
    /** [month] — с какого месяца действуют; [source] — откуда взяты, для показа. */
    class Saved(val month: String, val source: String, val table: EnergyNormTable)

    private var saved: List<Saved>? = null

    private fun folder(context: Context) = File(context.filesDir, "norms")

    /** По порядку месяцев. */
    @Synchronized
    fun all(context: Context): List<Saved> = saved ?: (folder(context).listFiles { file -> file.extension == "csv" }.orEmpty().sortedBy { it.name }.map { file ->
        val text = file.readText()
        Saved(file.nameWithoutExtension, text.lineSequence().first().removePrefix("#"), EnergyNormTable.parse(text))
    }).also { saved = it }

    @Synchronized
    fun save(context: Context, month: String, source: String, table: EnergyNormTable) {
        val folder = folder(context).apply { mkdirs() }
        val draft = File(folder, "$month.tmp")
        draft.writeText("#${source.replace(Regex("\\s+"), " ")}\n${table.toText()}")
        check(draft.renameTo(File(folder, "$month.csv"))) { "Нормы не сохранились" }
        saved = null
    }

    @Synchronized
    fun delete(context: Context, month: String) {
        File(folder(context), "$month.csv").delete()
        saved = null
    }
}
