package app.weddingcue.model

object DeckPalette {
    const val ROSE = 0xFFB76E79.toInt()
    const val GOLD = 0xFFC4A574.toInt()
    const val BLUE = 0xFF3D7EDB.toInt()
    const val GREEN = 0xFF3E9B6D.toInt()
    const val VIOLET = 0xFF7A5AF5.toInt()
    const val RED = 0xFFD4534E.toInt()
    const val TEAL = 0xFF2A9D8F.toInt()
    const val ORANGE = 0xFFE07A3B.toInt()

    val choices = intArrayOf(ROSE, GOLD, BLUE, GREEN, VIOLET, RED, TEAL, ORANGE)
    const val DEFAULT_A = ROSE
    const val DEFAULT_B = GOLD
}
