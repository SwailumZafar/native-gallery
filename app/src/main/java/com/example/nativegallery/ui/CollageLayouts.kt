package com.example.nativegallery.ui

enum class CollageTemplate(val label: String) {
    Grid("Grid"), Bento("Bento"), Filmstrip("Filmstrip"), Polaroid("Polaroid"),
    Columns("Columns"), HeroLeft("Hero left"), HeroRight("Hero right"),
    Spotlight("Spotlight"), Mosaic("Mosaic"), Staggered("Staggered")
}

internal data class CollageSlot(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** One geometry model drives the animated preview, layout thumbnails and exported image. */
internal fun collageSlots(count: Int, template: CollageTemplate, width: Float, height: Float,
    pad: Float = 0f, gap: Float = 0f): List<CollageSlot> {
    if (count <= 0 || width <= 0 || height <= 0) return emptyList()
    val bounds = CollageSlot(pad, pad, width - pad, height - pad)
    fun rows(area: CollageSlot, sizes: List<Int>, weights: List<Float> = sizes.map { 1f }): List<CollageSlot> {
        val result = mutableListOf<CollageSlot>()
        val availableHeight = area.height - gap * (sizes.size - 1)
        var top = area.top
        sizes.forEachIndexed { row, columns ->
            val rowHeight = availableHeight * weights[row] / weights.sum()
            val cellWidth = (area.width - gap * (columns - 1)) / columns
            repeat(columns) { column ->
                val left = area.left + column * (cellWidth + gap)
                result += CollageSlot(left, top, left + cellWidth, top + rowHeight)
            }
            top += rowHeight + gap
        }
        return result
    }
    fun grid(area: CollageSlot, amount: Int, columns: Int): List<CollageSlot> {
        if (amount == 0) return emptyList()
        return rows(area, (0 until amount step columns).map { minOf(columns, amount - it) })
    }
    fun heroLeft(): List<CollageSlot> {
        if (count == 1) return listOf(bounds)
        val heroRight = bounds.left + (bounds.width - gap) * 0.6f
        return listOf(CollageSlot(bounds.left, bounds.top, heroRight, bounds.bottom)) +
            grid(CollageSlot(heroRight + gap, bounds.top, bounds.right, bounds.bottom), count - 1, if (count > 5) 2 else 1)
    }
    return when (template) {
        CollageTemplate.Grid, CollageTemplate.Polaroid -> grid(bounds, count, if (count > 6) 3 else 2)
        CollageTemplate.Filmstrip -> rows(bounds, List(count) { 1 })
        CollageTemplate.Bento -> {
            if (count == 1) listOf(bounds) else {
                val heroBottom = bounds.top + (bounds.height - gap) * 0.56f
                listOf(CollageSlot(bounds.left, bounds.top, bounds.right, heroBottom)) +
                    grid(CollageSlot(bounds.left, heroBottom + gap, bounds.right, bounds.bottom), count - 1,
                        if (count <= 4) count - 1 else if (count <= 7) 3 else 4)
            }
        }
        CollageTemplate.HeroLeft -> heroLeft()
        CollageTemplate.HeroRight -> heroLeft().map { CollageSlot(width - it.right, it.top, width - it.left, it.bottom) }
        CollageTemplate.Columns, CollageTemplate.Staggered -> {
            val columns = minOf(count, 3)
            val columnWidth = (bounds.width - gap * (columns - 1)) / columns
            val result = mutableListOf<CollageSlot>()
            var remaining = count
            repeat(columns) { column ->
                val amount = (remaining + columns - column - 1) / (columns - column)
                remaining -= amount
                val left = bounds.left + column * (columnWidth + gap)
                val weights = List(amount) { row ->
                    if (template == CollageTemplate.Staggered && (row + column) % 2 == 0) 1.65f else 1f
                }
                result += rows(CollageSlot(left, bounds.top, left + columnWidth, bounds.bottom), List(amount) { 1 }, weights)
            }
            result
        }
        CollageTemplate.Spotlight -> {
            if (count < 3) heroLeft() else {
                val sideWidth = (bounds.width - gap * 2) * 0.25f
                val hero = CollageSlot(bounds.left + sideWidth + gap, bounds.top, bounds.right - sideWidth - gap, bounds.bottom)
                val leftCount = count / 2
                listOf(hero) + grid(CollageSlot(bounds.left, bounds.top, bounds.left + sideWidth, bounds.bottom), leftCount, 1) +
                    grid(CollageSlot(bounds.right - sideWidth, bounds.top, bounds.right, bounds.bottom), count - leftCount - 1, 1)
            }
        }
        CollageTemplate.Mosaic -> {
            val sizes = mutableListOf<Int>()
            var remaining = count
            while (remaining > 0) {
                val amount = minOf(remaining, if (sizes.size % 2 == 0) 2 else 3)
                sizes += amount
                remaining -= amount
            }
            rows(bounds, sizes, sizes.map { if (it == 1) 1.35f else if (it == 2) 1.1f else 0.85f })
        }
    }
}
