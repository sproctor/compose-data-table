package com.seanproctor.datatable

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.ParagraphIntrinsics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.resolveDefaults
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.unit.isSpecified
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class LazySlots {
    ColumnHeaders,
    Footer,
    FooterBackground,
}

private data class StickySlot(val isHeader: Boolean, val index: Int)

private data class BodySlot(val key: Any)

/**
 * A data table that composes and measures only the rows in its viewport, for tables with many
 * rows.
 *
 * Compared with [BasicDataTable]:
 * - Column widths can't depend on composed body cells, so columns take a [LazyTableColumnWidth]
 *   ([LazyTableColumnWidth.Fixed], [LazyTableColumnWidth.Flex], [LazyTableColumnWidth.Fraction],
 *   their combinations, or [LazyTableColumnWidth.PerRow] to fit content computed from the data).
 * - Rows are declared with [LazyDataTableScope.rows]/[LazyDataTableScope.items] and each row's
 *   builder only runs when the row is laid out. Sticky rows are declared with
 *   [LazyDataTableScope.headerRow] and [LazyDataTableScope.footerRow] instead of
 *   `isHeader`/`isFooter`.
 * - Rows that scroll out of view are disposed. Give rows a `key` to keep cell state attached to
 *   the right row when the data is reordered.
 *
 * With a [rowHeight] the scroll extent is exact. Without one, the height of rows that haven't been
 * measured yet is estimated from the average height of the rows measured so far, so
 * [DataTableScrollState.totalSize] can change while scrolling.
 *
 * @param columns The table's columns.
 * @param modifier Modifier for the table. Give it a bounded height (e.g. `fillMaxSize()`), or every
 * row will be composed.
 * @param state Scroll state, shared with [BasicDataTable].
 * @param separator Drawn at the bottom of each row except the last.
 * @param headerHeight Height used for intrinsic measurements of the column header row.
 * @param rowHeight Height of every row (including the column header row, as in [BasicDataTable]).
 * When unspecified, each row is as tall as its tallest cell.
 * @param contentPadding Padding around each cell's content.
 * @param headerBackgroundColor Background of the column header row.
 * @param footerBackgroundColor Background of the [footer].
 * @param footer Optional content stuck to the bottom of the table, above the [LazyDataTableScope.footerRow]s.
 * @param cellContentProvider Renders cells and headers (styling and sort UI).
 * @param cellTextStyle Style that [PerRowWidthScope.textWidth] measures with by default. Set it to
 * the style body cells are drawn with.
 * @param sortColumnIndex Index of the sorted column, if any.
 * @param sortAscending Whether the sorted column is ascending.
 * @param logger Optional logging of layout decisions, for debugging.
 * @param content Declares the rows.
 */
@Composable
fun BasicLazyDataTable(
    columns: List<LazyDataColumn>,
    modifier: Modifier = Modifier,
    state: DataTableState = rememberDataTableState(),
    separator: @Composable () -> Unit = { },
    headerHeight: Dp = Dp.Unspecified,
    rowHeight: Dp = Dp.Unspecified,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    headerBackgroundColor: Color = Color.Unspecified,
    footerBackgroundColor: Color = Color.Unspecified,
    footer: (@Composable () -> Unit)? = null,
    cellContentProvider: CellContentProvider = DefaultCellContentProvider,
    cellTextStyle: TextStyle = TextStyle.Default,
    sortColumnIndex: Int? = null,
    sortAscending: Boolean = true,
    logger: ((String) -> Unit)? = null,
    content: LazyDataTableScope.() -> Unit
) {
    val tableScope = LazyDataTableScopeImpl(content)
    val columnCount = columns.size
    val bodyCount = tableScope.bodyCount
    val stickyHeaderCount = tableScope.stickyHeaders.size
    val stickyFooterCount = tableScope.stickyFooters.size

    fun checkCells(row: LazyTableRowScopeImpl, description: String) {
        check(row.cells.size <= columnCount) { "$description has too many cells." }
        check(row.cells.size >= columnCount) { "$description doesn't have enough cells." }
    }

    @Composable
    fun RowContent(row: LazyTableRowScopeImpl, showSeparator: Boolean) {
        Box(
            Modifier
                .background(row.backgroundColor)
                .fillMaxSize()
                .then(if (row.onClick != null) Modifier.clickable { row.onClick?.invoke() } else Modifier)
        ) {
            if (showSeparator) {
                Box(Modifier.align(Alignment.BottomStart)) {
                    separator()
                }
            }
        }
        row.cells.forEachIndexed { columnIndex, cellData ->
            Box(Modifier.padding(contentPadding)) {
                cellContentProvider.RowCellContent {
                    cellData(TableCellScopeImpl(columnIndex))
                }
            }
        }
    }

    // Slot content: the band's background first, then exactly one composable per cell.
    val columnHeadersContent = @Composable {
        Box(
            Modifier
                .background(headerBackgroundColor)
                .fillMaxSize()
        ) {
            Box(Modifier.align(Alignment.BottomStart)) {
                separator()
            }
        }
        columns.forEachIndexed { columnIndex, columnDefinition ->
            val sorted = columnIndex == sortColumnIndex
            cellContentProvider.HeaderCellContent(
                sorted = sorted,
                sortAscending = sortAscending,
                isSortIconTrailing = columnDefinition.isSortIconTrailing,
                onClick = columnDefinition.onSort?.let {
                    { it(columnIndex, if (sorted) !sortAscending else sortAscending) }
                }
            ) {
                Box(Modifier.padding(contentPadding)) {
                    columnDefinition.header()
                }
            }
        }
    }
    val stickyContents = List(stickyHeaderCount + stickyFooterCount) { i ->
        val isHeader = i < stickyHeaderCount
        val index = if (isHeader) i else i - stickyHeaderCount
        val row = LazyTableRowScopeImpl().apply {
            (if (isHeader) tableScope.stickyHeaders[index] else tableScope.stickyFooters[index])()
        }
        checkCells(row, if (isHeader) "Header row $index" else "Footer row $index")
        val showSeparator = isHeader || index < stickyFooterCount - 1
        StickySlot(isHeader, index) to @Composable { RowContent(row, showSeparator) }
    }
    // Built lazily and cached for this composition, so re-measuring while scrolling hands
    // SubcomposeLayout the same lambda and rows that stay on screen don't recompose.
    val bodyContents = HashMap<Int, @Composable () -> Unit>()
    fun bodyContent(bodyIndex: Int): @Composable () -> Unit = bodyContents.getOrPut(bodyIndex) {
        val row = tableScope.buildRow(bodyIndex)
        checkCells(row, "Row $bodyIndex")
        val showSeparator = bodyIndex < bodyCount - 1 || stickyFooterCount > 0
        @Composable { RowContent(row, showSeparator) }
    }
    val footerBackground = @Composable {
        Box(
            Modifier
                .background(footerBackgroundColor)
                .fillMaxSize()
        )
    }

    val layoutDirection = LocalLayoutDirection.current
    val textMeasurer = rememberTextMeasurer()
    val fontFamilyResolver = LocalFontFamilyResolver.current
    val heightCache = remember { RowHeightCache() }
    val perRowCache = remember { PerRowWidthCache() }
    val columnAlignment = columns.map { it.alignment }
    val verticalScroll = state.verticalScrollState
    val horizontalScroll = state.horizontalScrollState

    // Rows that leave the window aren't subcomposed in the next pass, so SubcomposeLayout disposes
    // their compositions (no reuse pool: a parked composition would keep its effects running).
    SubcomposeLayout(
        modifier = modifier
            .clip(RectangleShape)
            .then(verticalScroll.awaitLayoutModifier)
            .scrollable(
                state = verticalScroll,
                orientation = Orientation.Vertical,
                interactionSource = verticalScroll.internalInteractionSource,
            )
            .then(horizontalScroll.awaitLayoutModifier)
            .scrollable(
                state = horizontalScroll,
                orientation = Orientation.Horizontal,
                interactionSource = horizontalScroll.internalInteractionSource,
            )
    ) { constraints ->
        val fixedRowHeight = if (rowHeight.isSpecified) rowHeight.roundToPx() else null
        heightCache.ensure(bodyCount, constraints.minWidth, constraints.maxWidth, density, fontScale)

        fun estimatedHeight(bodyIndex: Int): Int? =
            fixedRowHeight ?: heightCache.heightOf(bodyIndex) ?: heightCache.averageHeight

        fun estimatedBodyHeight(): Int =
            if (fixedRowHeight != null) fixedRowHeight * bodyCount else heightCache.estimatedTotal(bodyCount)

        // Pull the scroll position back in range first if the content shrank since the last pass.
        if (constraints.hasBoundedHeight) {
            verticalScroll.coerceOffset(heightCache.chromeHeight + estimatedBodyHeight() - constraints.maxHeight)
        }
        val scrollOffset = verticalScroll.offset

        // Window of body coordinates to fill. It's the whole viewport height, which over-covers
        // the area under the sticky headers and footers by a row or two.
        val windowEnd: Long = if (constraints.hasBoundedHeight) {
            scrollOffset.toLong() + constraints.maxHeight
        } else {
            Long.MAX_VALUE
        }

        // First body row intersecting the window, and its (estimated) top.
        var firstBody = 0
        var firstBodyTop = 0L
        if (fixedRowHeight != null) {
            if (fixedRowHeight > 0) {
                firstBody = (scrollOffset / fixedRowHeight).coerceAtMost(max(0, bodyCount - 1))
                firstBodyTop = firstBody.toLong() * fixedRowHeight
            }
        } else {
            while (firstBody < bodyCount - 1) {
                val height = estimatedHeight(firstBody) ?: break
                if (firstBodyTop + height > scrollOffset) break
                firstBodyTop += height
                firstBody++
            }
        }

        fun subcomposeBody(bodyIndex: Int) = RowMeasurables(
            subcompose(BodySlot(tableScope.keyOf(bodyIndex)), bodyContent(bodyIndex)),
            columnCount,
        )

        // Body rows expected to cover the window. With no height known yet, start with one row and
        // let the fill loop below add more once real heights are measured.
        val bodyMeasurables = mutableListOf<RowMeasurables>()
        var nextBody = firstBody
        var plannedBottom = firstBodyTop
        while (nextBody < bodyCount && plannedBottom < windowEnd) {
            bodyMeasurables += subcomposeBody(nextBody)
            plannedBottom += estimatedHeight(nextBody) ?: Int.MAX_VALUE
            nextBody++
        }

        val columnHeaders = RowMeasurables(
            subcompose(LazySlots.ColumnHeaders, columnHeadersContent),
            columnCount,
            isColumnHeader = true,
        )
        val stickyRows = stickyContents.map { (slot, slotContent) ->
            RowMeasurables(subcompose(slot, slotContent), columnCount)
        }
        val stickyHeaders = stickyRows.subList(0, stickyHeaderCount)
        val stickyFooters = stickyRows.subList(stickyHeaderCount, stickyRows.size)

        // Resolve column widths from the column header row, the sticky rows and PerRow functions.
        val nonBodyRows = listOf(columnHeaders) + stickyRows
        fun intrinsicHeight(row: RowMeasurables) =
            (if (row.isColumnHeader) headerHeight else rowHeight).roundToPxOrInf(this)

        val horizontalPadding = contentPadding.calculateStartPadding(layoutDirection).roundToPx() +
            contentPadding.calculateEndPadding(layoutDirection).roundToPx()
        val perRowScope = PerRowWidthScopeImpl(this, textMeasurer, cellTextStyle, fontFamilyResolver, layoutDirection)

        fun resolve(spec: LazyTableColumnWidth.Inflexible, column: Int): Int = when (spec) {
            is LazyTableColumnWidth.Fixed -> spec.width.roundToPx()
            is LazyTableColumnWidth.Fraction ->
                if (constraints.hasBoundedWidth) (constraints.maxWidth * spec.fraction).roundToInt() else 0

            is LazyTableColumnWidth.PerRow -> {
                val bodyWidth = perRowCache.widthOf(spec, column, bodyCount, perRowScope)
                    ?.let { it + horizontalPadding } ?: 0
                nonBodyRows.fold(bodyWidth) { acc, row ->
                    max(acc, row.cell(column).maxIntrinsicWidth(intrinsicHeight(row)))
                }
            }

            is LazyTableColumnWidth.Min -> min(resolve(spec.a, column), resolve(spec.b, column))
            is LazyTableColumnWidth.Max -> max(resolve(spec.a, column), resolve(spec.b, column))
        }

        var totalFlex = 0f
        val columnWidths = IntArray(columnCount)
        for (column in 0 until columnCount) {
            val spec = columns[column].width
            val base = spec.inflexibleBase
            columnWidths[column] = if (base != null) {
                resolve(base, column)
            } else {
                nonBodyRows.maxOfOrNull { it.cell(column).minIntrinsicWidth(intrinsicHeight(it)) } ?: 0
            }
            totalFlex += spec.flexValue
        }
        perRowCache.retainColumns(columnCount)
        val neededColumnWidth = columnWidths.sum()
        var remainingSpace = max(constraints.minWidth, neededColumnWidth) - neededColumnWidth

        // Grow flexible columns to fill the minimum width (the whole width with fillMaxWidth).
        if (totalFlex > 0 && remainingSpace > 0) {
            for (column in 0 until columnCount) {
                val flex = columns[column].width.flexValue
                if (flex > 0) {
                    val roundedSpace = (remainingSpace * (flex / totalFlex)).roundToInt()
                    totalFlex -= flex
                    if (totalFlex > 0) {
                        columnWidths[column] += roundedSpace
                        remainingSpace -= roundedSpace
                    } else {
                        columnWidths[column] += remainingSpace
                        remainingSpace = 0
                    }
                }
            }
        }

        val totalWidth = columnWidths.sum()
        val tableWidth = totalWidth.coerceIn(constraints.minWidth, constraints.maxWidth)

        fun RowMeasurables.measureRow(isHeader: Boolean, isFooter: Boolean): MeasuredTableRow {
            val cells = List(columnCount) { column ->
                cell(column).measure(Constraints(minWidth = 0, maxWidth = columnWidths[column]))
            }
            val height = fixedRowHeight ?: cells.maxOfOrNull { it.height } ?: 0
            return MeasuredTableRow(
                isHeader = isHeader,
                isFooter = isFooter,
                height = height,
                background = background.measure(Constraints.fixed(tableWidth, height)),
                cells = cells,
                columnWidths = columnWidths,
                columnAlignment = columnAlignment,
                layoutDirection = layoutDirection,
            )
        }

        val headerRows = buildList {
            add(columnHeaders.measureRow(isHeader = true, isFooter = false))
            stickyHeaders.forEach { add(it.measureRow(isHeader = true, isFooter = false)) }
        }
        val footerRows = stickyFooters.mapTo(mutableListOf()) { it.measureRow(isHeader = false, isFooter = true) }

        val measuredBody = mutableListOf<MeasuredTableRow>()
        var bodyBottom = firstBodyTop
        bodyMeasurables.forEachIndexed { i, row ->
            val measured = row.measureRow(isHeader = false, isFooter = false)
            heightCache.record(firstBody + i, measured.height)
            measuredBody += measured
            bodyBottom += measured.height
        }
        // Heights turned out smaller than estimated: keep adding rows until the window is full.
        while (nextBody < bodyCount && bodyBottom < windowEnd) {
            val measured = subcomposeBody(nextBody).measureRow(isHeader = false, isFooter = false)
            heightCache.record(nextBody, measured.height)
            measuredBody += measured
            bodyBottom += measured.height
            nextBody++
        }

        if (footer != null) {
            val footerPlaceables = subcompose(LazySlots.Footer, footer).map {
                it.measure(Constraints(minWidth = max(constraints.minWidth, tableWidth)))
            }
            val height = footerPlaceables.maxOfOrNull { it.height } ?: 0
            val footerBackgroundPlaceable = subcompose(LazySlots.FooterBackground, footerBackground)
                .firstOrNull()
                ?.measure(Constraints.fixed(tableWidth, height))
            // The footer slot sits above the sticky footer rows.
            footerRows.add(
                0,
                MeasuredTableRow(
                    isHeader = false,
                    isFooter = true,
                    height = height,
                    background = footerBackgroundPlaceable,
                    cells = footerPlaceables,
                    columnWidths = null,
                    columnAlignment = null,
                    layoutDirection = layoutDirection,
                )
            )
        }

        val chromeHeight = headerRows.sumOf { it.height } + footerRows.sumOf { it.height }
        heightCache.chromeHeight = chromeHeight
        val totalHeight = chromeHeight + estimatedBodyHeight()
        val tableSize = constraints.constrain(IntSize(tableWidth, max(constraints.minHeight, totalHeight)))
        logger?.invoke(
            "Lazy data table size: $tableSize, body rows ${firstBody until firstBody + measuredBody.size} of $bodyCount"
        )

        verticalScroll.totalSize = totalHeight
        horizontalScroll.totalSize = totalWidth
        verticalScroll.viewportSize = tableSize.height
        horizontalScroll.viewportSize = tableSize.width
        // Estimates may have been corrected by this pass; the next pass uses the new range.
        verticalScroll.coerceOffset(totalHeight - tableSize.height)
        horizontalScroll.coerceOffset(totalWidth - tableSize.width)

        layout(tableSize.width, tableSize.height) {
            val viewportHeight = tableSize.height
            val offsetX = -horizontalScroll.offset
            var headerOffset = 0
            headerRows.forEach { row ->
                row.place(this, offsetX, headerOffset, 0, viewportHeight)
                headerOffset += row.height
            }
            var footerOffset = viewportHeight
            footerRows.asReversed().forEach { row ->
                footerOffset -= row.height
                row.place(this, offsetX, footerOffset, 0, viewportHeight)
            }
            var top = firstBodyTop - scrollOffset
            measuredBody.forEach { row ->
                val y = top.toInt()
                top += row.height
                if (y > -row.height && y < viewportHeight) {
                    row.place(this, offsetX, y + headerOffset, upperBound = headerOffset, lowerBound = footerOffset)
                }
            }
        }
    }
}

/** The measurables of one row's slot: its background followed by one per cell. */
private class RowMeasurables(
    measurables: List<Measurable>,
    columnCount: Int,
    val isColumnHeader: Boolean = false,
) {
    init {
        check(measurables.size == columnCount + 1) {
            "Each cell must emit exactly one layout; got ${measurables.size - 1} for $columnCount columns."
        }
    }

    val background: Measurable = measurables[0]
    private val cells: List<Measurable> = measurables.subList(1, measurables.size)

    fun cell(column: Int): Measurable = cells[column]
}

private class PerRowWidthScopeImpl(
    density: Density,
    override val textMeasurer: TextMeasurer,
    override val cellTextStyle: TextStyle,
    private val fontFamilyResolver: FontFamily.Resolver,
    private val layoutDirection: LayoutDirection,
) : PerRowWidthScope, Density by density {
    // Columns often repeat values (statuses, units), so remember widths for this pass.
    private val widths = HashMap<Pair<String, TextStyle>, Float>()

    override fun textWidth(text: String, style: TextStyle): Dp {
        // Intrinsics only shape the text; no line breaking or paragraph layout is needed.
        val width = widths.getOrPut(text to style) {
            ParagraphIntrinsics(
                text = text,
                style = resolveDefaults(style, layoutDirection),
                annotations = emptyList(),
                density = this,
                fontFamilyResolver = fontFamilyResolver,
                placeholders = emptyList(),
                softWrap = false,
            ).maxIntrinsicWidth
        }
        return ceil(width).toDp()
    }
}

/**
 * Max of each [LazyTableColumnWidth.PerRow] column's per-row widths, in px. Recomputed when the
 * column's identity ([LazyTableColumnWidth.PerRow.key], else the instance), the row count, the
 * density, the font scale or the default cell text style changes.
 */
private class PerRowWidthCache {
    private class Entry(val key: List<Any>, val width: Int)

    private val entries = HashMap<Int, Entry>()

    fun widthOf(
        spec: LazyTableColumnWidth.PerRow,
        column: Int,
        bodyCount: Int,
        scope: PerRowWidthScopeImpl,
    ): Int? {
        if (bodyCount == 0) return null
        val identity: Any = spec.key ?: spec
        val key = listOf(identity, bodyCount, scope.density, scope.fontScale, scope.cellTextStyle)
        entries[column]?.takeIf { it.key == key }?.let { return it.width }
        var width = 0
        for (row in 0 until bodyCount) {
            val rowWidth = spec.width(scope, row)
            if (rowWidth.isSpecified && rowWidth.isFinite) {
                width = max(width, with(scope) { rowWidth.roundToPx() })
            }
        }
        entries[column] = Entry(key, width)
        return width
    }

    fun retainColumns(columnCount: Int) {
        entries.keys.removeAll { it >= columnCount }
    }
}

/**
 * Heights of body rows measured so far, used to estimate the scroll extent and to find the first
 * visible row when there's no fixed row height. Reset when the row count or the width constraints
 * change, since either can change every row's height.
 */
private class RowHeightCache {
    private var heights = IntArray(0)
    private var knownSum = 0L
    private var knownCount = 0
    private var key: List<Any>? = null

    /** Height of everything that isn't a body row (headers, footers) in the last pass. */
    var chromeHeight = 0

    fun ensure(bodyCount: Int, minWidth: Int, maxWidth: Int, density: Float, fontScale: Float) {
        val newKey = listOf(bodyCount, minWidth, maxWidth, density, fontScale)
        if (newKey != key) {
            key = newKey
            heights = IntArray(bodyCount) { -1 }
            knownSum = 0
            knownCount = 0
        }
    }

    fun heightOf(bodyIndex: Int): Int? = heights[bodyIndex].takeIf { it >= 0 }

    val averageHeight: Int?
        get() = if (knownCount == 0) null else (knownSum / knownCount).toInt()

    fun record(bodyIndex: Int, height: Int) {
        val old = heights[bodyIndex]
        if (old >= 0) {
            knownSum -= old
        } else {
            knownCount++
        }
        heights[bodyIndex] = height
        knownSum += height
    }

    fun estimatedTotal(bodyCount: Int): Int {
        val average = averageHeight ?: return knownSum.toInt()
        return (knownSum + (bodyCount - knownCount).toLong() * average)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
}
