package ru.traindriver.routes

/** Файлы, которыми поделились из другой программы (CamScanner, галерея): уже скопированы в
 *  [DocumentFiles] и ждут, к какому документу их приложить. */
object SharedFiles {
    private val waiting = mutableListOf<String>()

    fun add(names: List<String>) { waiting.addAll(names) }

    fun take(): List<String> = waiting.toList().also { waiting.clear() }
}
