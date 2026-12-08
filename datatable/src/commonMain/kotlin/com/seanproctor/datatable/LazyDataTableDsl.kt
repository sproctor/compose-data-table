/*
 * Copyright 2026 Sean Proctor
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.seanproctor.datatable

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Declares the rows of a [BasicLazyDataTable].
 *
 * The declarations themselves are cheap: a row's builder (the lambda passed to [row] or [rows])
 * only runs when that row is about to be laid out, i.e. when it's on screen.
 */
@DataTableScopeMarker
interface LazyDataTableScope {
    /** Adds one body row. [key] identifies it across data changes; it must be unique if given. */
    fun row(key: Any? = null, content: LazyTableRowScope.() -> Unit)

    /**
     * Adds [count] body rows. [content] receives the row's index within this call.
     * [key] identifies a row across data changes (so its cells keep their state when rows move);
     * keys must be unique within the table.
     */
    fun rows(
        count: Int,
        key: ((index: Int) -> Any)? = null,
        content: LazyTableRowScope.(index: Int) -> Unit,
    )

    /** Adds a row that sticks to the top of the table, below the column headers. Always composed. */
    fun headerRow(content: LazyTableRowScope.() -> Unit)

    /** Adds a row that sticks to the bottom of the table, below the `footer` content. Always composed. */
    fun footerRow(content: LazyTableRowScope.() -> Unit)
}

/** Adds a body row for each of [items]. */
inline fun <T> LazyDataTableScope.items(
    items: List<T>,
    noinline key: ((item: T) -> Any)? = null,
    crossinline content: LazyTableRowScope.(item: T) -> Unit,
) = rows(
    count = items.size,
    key = if (key != null) { index -> key(items[index]) } else null,
) { content(items[it]) }

/** Adds a body row for each of [items], passing the item's index too. */
inline fun <T> LazyDataTableScope.itemsIndexed(
    items: List<T>,
    noinline key: ((index: Int, item: T) -> Any)? = null,
    crossinline content: LazyTableRowScope.(index: Int, item: T) -> Unit,
) = rows(
    count = items.size,
    key = if (key != null) { index -> key(index, items[index]) } else null,
) { content(it, items[it]) }

/** Builds one row of a [BasicLazyDataTable]: one [cell] per column, plus row-level settings. */
@DataTableScopeMarker
interface LazyTableRowScope {
    var onClick: (() -> Unit)?
    var backgroundColor: Color

    fun cell(content: @Composable TableCellScope.() -> Unit)
}

internal class LazyTableRowScopeImpl : LazyTableRowScope {
    override var onClick: (() -> Unit)? = null
    override var backgroundColor: Color = Color.Unspecified
    val cells = mutableListOf<@Composable TableCellScope.() -> Unit>()

    override fun cell(content: @Composable TableCellScope.() -> Unit) {
        cells += content
    }
}

private class RowInterval(
    val start: Int,
    val count: Int,
    val key: ((index: Int) -> Any)?,
    val content: LazyTableRowScope.(index: Int) -> Unit,
)

/** Slot key of a body row without a user key. */
internal data class DefaultRowKey(val index: Int)

internal class LazyDataTableScopeImpl(content: LazyDataTableScope.() -> Unit) : LazyDataTableScope {
    private val intervals = mutableListOf<RowInterval>()
    val stickyHeaders = mutableListOf<LazyTableRowScope.() -> Unit>()
    val stickyFooters = mutableListOf<LazyTableRowScope.() -> Unit>()
    var bodyCount = 0
        private set

    init {
        apply(content)
    }

    override fun row(key: Any?, content: LazyTableRowScope.() -> Unit) {
        rows(1, if (key != null) { _ -> key } else null) { content() }
    }

    override fun rows(count: Int, key: ((index: Int) -> Any)?, content: LazyTableRowScope.(index: Int) -> Unit) {
        require(count >= 0) { "count must not be negative: $count" }
        require(count <= Int.MAX_VALUE - bodyCount) { "Too many rows: $bodyCount + $count exceeds Int.MAX_VALUE" }
        if (count == 0) return
        intervals += RowInterval(bodyCount, count, key, content)
        bodyCount += count
    }

    override fun headerRow(content: LazyTableRowScope.() -> Unit) {
        stickyHeaders += content
    }

    override fun footerRow(content: LazyTableRowScope.() -> Unit) {
        stickyFooters += content
    }

    private fun intervalOf(bodyIndex: Int): RowInterval {
        var low = 0
        var high = intervals.size - 1
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (intervals[mid].start <= bodyIndex) low = mid else high = mid - 1
        }
        return intervals[low]
    }

    fun keyOf(bodyIndex: Int): Any {
        val interval = intervalOf(bodyIndex)
        return interval.key?.invoke(bodyIndex - interval.start) ?: DefaultRowKey(bodyIndex)
    }

    fun buildRow(bodyIndex: Int): LazyTableRowScopeImpl {
        val interval = intervalOf(bodyIndex)
        return LazyTableRowScopeImpl().apply { interval.content(this, bodyIndex - interval.start) }
    }
}
