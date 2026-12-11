package io.github.ac50.pintodo.core

/** Whether a panel [width] wide at [left] has its centre nearer the right of an area [areaWidth] wide; dead centre is left. */
fun hugsRight(left: Int, width: Int, areaWidth: Int): Boolean = 2 * left + width > areaWidth
