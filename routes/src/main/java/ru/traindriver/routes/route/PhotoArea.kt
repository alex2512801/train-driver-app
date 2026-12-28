package ru.traindriver.routes.route

/** Прочитанное с фото и место на снимке, где оно стоит: его показывают рядом, чтобы сверить. */
interface PhotoArea {
    val top: Float
    val bottom: Float
    val left: Float get() = 0f
    val right: Float get() = Float.MAX_VALUE
}
