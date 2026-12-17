package com.ncerv.livetaptiktok

data class TapPoint(val x: Int, val y: Int)

object TapCoordinates {
    fun center(leftOnScreen: Int, topOnScreen: Int, width: Int, height: Int): TapPoint {
        require(width > 0 && height > 0) { "Marker dimensions must be positive" }
        return TapPoint(
            x = leftOnScreen + width / 2,
            y = topOnScreen + height / 2
        )
    }

    fun contains(pointX: Int, pointY: Int, left: Int, top: Int, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        return pointX >= left && pointX < left + width &&
            pointY >= top && pointY < top + height
    }
}
