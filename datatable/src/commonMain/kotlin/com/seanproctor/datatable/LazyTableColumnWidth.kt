/*
 * Copyright 2019 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.seanproctor.datatable

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp

/**
 * Width of a [LazyDataColumn] in a [BasicLazyDataTable].
 *
 * Unlike [TableColumnWidth], none of these options measure composed body cells, because a lazy
 * table only composes the rows on screen. A column can still fit its content using [PerRow], which
 * computes each row's width from the row's data without composing it.
 */
sealed class LazyTableColumnWidth(internal val flexValue: Float) {

    /** A column width that doesn't grow into leftover space. */
    sealed class Inflexible : LazyTableColumnWidth(flexValue = 0f) {
        /**
         * Starts at the width of the receiver, then takes a share of the remaining horizontal space
         * according to [flex], like [Flex].
         */
        fun flexible(flex: Float): LazyTableColumnWidth = Flexible(flex, this)
    }

    /** Sizes the column to [width]. */
    data class Fixed(val width: Dp) : Inflexible()

    /**
     * Sizes the column to a [fraction] of the table's maximum width constraint, or 0 when that
     * constraint is infinite.
     */
    data class Fraction(val fraction: Float) : Inflexible()

    /**
     * Sizes the column to fit its content without composing its cells: the widest of
     * - the value [width] returns for each body row, plus the table's horizontal `contentPadding`;
     * - the measured width of the column's header cell and of its cells in sticky header/footer rows.
     *
     * [width] is called once for every body row (not just the visible ones) the first time the
     * table is measured, and again only when the column's identity or the number of rows changes.
     * The table gives it nothing but the row index and tracks nothing else: if the result depends
     * on anything besides the data (a `TextMeasurer`, the density, a text style, ...), include
     * that in [key]. Keep it cheap, e.g. the measured width of the string the cell will show.
     *
     * The column's identity is [key] when one is given, otherwise this [PerRow] instance:
     * - With a [key], pass everything the widths depend on (e.g.
     *   `PerRow(key = listOf(packages, textStyle, density)) { ... }`). Widths are recomputed
     *   exactly when the key changes (by `equals`), even if a new [PerRow] is created on every
     *   recomposition.
     * - Without a [key], widths are recomputed whenever a new [PerRow] instance is passed, and
     *   never otherwise.
     *
     * @param key Optional value identifying everything the widths are computed from.
     * @param width Returns the content width of the body row at `rowIndex` (counting body rows
     * only, in the order they were declared). Non-finite results such as [Dp.Unspecified] count
     * as 0.
     */
    class PerRow(
        val key: Any? = null,
        val width: (rowIndex: Int) -> Dp,
    ) : Inflexible()

    /** Sizes the column to the smaller of [a] and [b], e.g. `Min(PerRow { ... }, Fixed(240.dp))`. */
    data class Min(val a: Inflexible, val b: Inflexible) : Inflexible()

    /** Sizes the column to the larger of [a] and [b]. */
    data class Max(val a: Inflexible, val b: Inflexible) : Inflexible()

    /**
     * Takes a share of the remaining horizontal space according to [flex]. Its starting width is
     * the widest minimum intrinsic width of the column's header cell and sticky-row cells; body
     * rows are not considered.
     */
    data class Flex(val flex: Float) : LazyTableColumnWidth(flex)

    private data class Flexible(val flex: Float, val base: Inflexible) : LazyTableColumnWidth(flex)

    /** The inflexible part of this width, if any (`Flex` has none). */
    internal val inflexibleBase: Inflexible?
        get() = when (this) {
            is Inflexible -> this
            is Flexible -> base
            is Flex -> null
        }
}

/**
 * A column of a [BasicLazyDataTable].
 *
 * @param alignment How cells are aligned within the column.
 * @param width How the column's width is computed. See [LazyTableColumnWidth].
 * @param onSort Called with the column index and the new sort direction when the header is clicked.
 * @param isSortIconTrailing Whether the sort icon is drawn after the header content.
 * @param header The header cell's content.
 */
data class LazyDataColumn(
    val alignment: Alignment = Alignment.CenterStart,
    val width: LazyTableColumnWidth = LazyTableColumnWidth.Flex(1f),
    val onSort: ((columnIndex: Int, ascending: Boolean) -> Unit)? = null,
    val isSortIconTrailing: Boolean = true,
    val header: @Composable () -> Unit,
)
