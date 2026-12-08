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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.*
import kotlin.math.max
import kotlin.math.roundToInt

private data class RowKey(val row: Int)

private enum class SlotsEnum {
    Main,
    Footer,
    FooterBackground,
}

/**
 * A composable function that renders a customizable data table with support for scrolling,
 * sorting, headers, footers, and flexible column sizing.
 *
 * @param columns List of column definitions that specify width, alignment, header content,
 * and optional sort handlers for each column.
 * @param modifier Modifier to be applied to the table container.
 * @param state State object for managing scroll positions. Use [rememberDataTableState] to create.
 * @param separator Composable function to render separators between rows. Defaults to no separator.
 * @param headerHeight The fixed height for the header row. Defaults to [Dp.Unspecified].
 * @param rowHeight The height for data rows. Defaults to [Dp.Unspecified].
 * @param contentPadding Padding applied to the content within each cell. Defaults to 16.dp horizontal padding.
 * @param headerBackgroundColor Background color for the header row. Defaults to [Color.Unspecified].
 * @param footerBackgroundColor Background color for the footer section. Defaults to [Color.Unspecified].
 * @param footer Optional composable function to render footer content below the table.
 * @param cellContentProvider Provider for rendering cell content with custom styling and behavior.
 * Defaults to [DefaultCellContentProvider].
 * @param sortColumnIndex The index of the currently sorted column, or null if no column is sorted.
 * @param sortAscending Whether the sorted column is in ascending order. Defaults to true.
 * @param logger Optional logging function for debugging table layout measurements.
 * @param selectable Whether to show a leading checkbox column for selecting rows. Each row's
 * selection is controlled by [TableRowScope.selected] and [TableRowScope.onSelectedChange].
 * @param selectAllState State of the "select all" checkbox in the header. When null, it is derived
 * from the [TableRowScope.selected] values of the rows that can be selected.
 * @param onSelectAllChange Called when the header checkbox is clicked, with `true` to select all
 * rows or `false` to clear the selection. When null, or when [selectAllState] is null and no row can be selected, the header checkbox is disabled.
 * @param selectedRowColor Color drawn over the background of selected rows. Defaults to
 * [Color.Unspecified] (no tint).
 * @param content Lambda with [DataTableScope] receiver that defines the table rows and their cells.
 *
 * @sample
 * ```
 * BasicDataTable(
 *     columns = listOf(
 *         DataColumn(width = TableColumnWidth.Fixed(100.dp)) { Text("Name") },
 *         DataColumn(width = TableColumnWidth.Flex(1f)) { Text("Description") }
 *     ),
 *     headerHeight = 56.dp,
 *     rowHeight = 52.dp
 * ) {
 *     row {
 *         cell { Text("John Doe") }
 *         cell { Text("Software Engineer") }
 *     }
 * }
 * ```
 */
@Composable
fun BasicDataTable(
    columns: List<DataColumn>,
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
    sortColumnIndex: Int? = null,
    sortAscending: Boolean = true,
    logger: ((String) -> Unit)? = null,
    selectable: Boolean = false,
    selectAllState: ToggleableState? = null,
    onSelectAllChange: ((Boolean) -> Unit)? = null,
    selectedRowColor: Color = Color.Unspecified,
    content: DataTableScope.() -> Unit
) {
    val headerIndexes = mutableListOf<Int>()
    val footerIndexes = mutableListOf<Int>()

    val tableScope = DataTableScopeImpl(content)
    // When selectable, a checkbox column is placed before the caller's columns. Caller-facing
    // column indexes (sortColumnIndex, onSort, TableCellScope.columnIndex) are unaffected.
    val effectiveColumns = if (selectable) listOf(SelectionColumn) + columns else columns
    val headerSelectionState = if (selectable) {
        selectAllState ?: tableScope.deriveSelectAllState()
    } else {
        ToggleableState.Off
    }
    // With a derived state, "select all" only makes sense when some row can be selected.
    val selectAllEnabled = selectAllState != null || tableScope.tableRows.any { it.isSelectable }
    val cellContents = @Composable {
        with(tableScope) {
            if (selectable) {
                Box(Modifier.padding(contentPadding)) {
                    cellContentProvider.HeaderSelectionCellContent(
                        state = headerSelectionState,
                        onClick = onSelectAllChange?.takeIf { selectAllEnabled }?.let {
                            { it(headerSelectionState != ToggleableState.On) }
                        },
                    )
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
                    // Must have exactly 1 Composable per cell
                    Box(Modifier.padding(contentPadding)) {
                        columnDefinition.header()
                    }
                }
            }

            tableRows.forEachIndexed { rowIndex, rowScope ->
                with(rowScope) {
                    if (isHeader) {
                        headerIndexes.add(rowIndex)
                    }
                    if (isFooter) {
                        footerIndexes.add(rowIndex)
                    }
                    check(cells.size <= columns.size) { "Row $rowIndex has too many cells." }
                    check(cells.size >= columns.size) { "Row $rowIndex doesn't have enough cells." }
                    if (selectable) {
                        // When the whole row is the toggle, it carries the checkbox semantics;
                        // hide the cell's checkbox so accessibility services don't see two.
                        val rowIsToggle = onClick == null && isSelectable
                        // Must have exactly 1 Composable per cell
                        Box(
                            Modifier
                                .padding(contentPadding)
                                .then(if (rowIsToggle) Modifier.clearAndSetSemantics { } else Modifier)
                        ) {
                            if (!isHeader && !isFooter) {
                                cellContentProvider.SelectionCellContent(
                                    selected = selected,
                                    enabled = isSelectable,
                                    // The row handles clicks and focus when it is the toggle.
                                    onSelectedChange = if (rowIsToggle) null else onSelectedChange,
                                )
                            }
                        }
                    }
                    cells.forEachIndexed { index, cellData ->
                        // Must have exactly 1 Composable per cell
                        Box(Modifier.padding(contentPadding)) {
                            cellContentProvider.RowCellContent {
                                cellData(TableCellScopeImpl(index))
                            }
                        }
                    }
                }
            }
        }
    }

    val layoutDirection = LocalLayoutDirection.current
    val columnCount = effectiveColumns.size
    val rowCount = tableScope.tableRows.size + 1

    SubcomposeLayout(
        modifier
            .clip(RectangleShape)
            .then(state.verticalScrollState.awaitLayoutModifier)
            .scrollable(
                state = state.verticalScrollState,
                orientation = Orientation.Vertical,
                interactionSource = state.verticalScrollState.internalInteractionSource,
            )
            .then(state.horizontalScrollState.awaitLayoutModifier)
            .scrollable(
                state = state.horizontalScrollState,
                orientation = Orientation.Horizontal,
                interactionSource = state.horizontalScrollState.internalInteractionSource,
            )
    ) { constraints ->
        val cellMeasurables = subcompose(SlotsEnum.Main, cellContents)
        fun measurableAt(row: Int, column: Int) = cellMeasurables[row * columnCount + column]
        val placeables = Array(rowCount) { arrayOfNulls<Placeable>(columnCount) }

        // Compute column widths and collect flex information.
        var totalFlex = 0f
        val columnWidths = Array(columnCount) { 0 }
        var minTableWidth = 0
        var neededColumnWidth = 0
        for (column in 0 until columnCount) {
            val spec = effectiveColumns[column].width
            val cells = List(rowCount) { row ->
                TableMeasurable(
                    preferredWidth = {
                        placeables[row][column]?.width
                            ?: measurableAt(row, column).measure(Constraints())
                                .also { placeables[row][column] = it }.width
                    },
                    minIntrinsicWidth = {
                        val heightDp = if (row == 0) {
                            headerHeight
                        } else {
                            rowHeight
                        }
                        measurableAt(row, column).minIntrinsicWidth(heightDp.roundToPxOrInf(this))
                    },
                    maxIntrinsicWidth = {
                        val heightDp = if (row == 0) {
                            headerHeight
                        } else {
                            rowHeight
                        }
                        measurableAt(row, column).maxIntrinsicWidth(heightDp.roundToPxOrInf(this))
                    }
                )
            }
            minTableWidth += spec.minIntrinsicWidth(
                cells,
                constraints.maxWidth,
                this,
                constraints.maxHeight
            )
            columnWidths[column] = spec.preferredWidth(cells, constraints.maxWidth, this)
            neededColumnWidth += columnWidths[column]
            totalFlex += spec.flexValue
        }
        val availableSpace =
            if (constraints.maxWidth == Constraints.Infinity) constraints.maxWidth else max(
                constraints.minWidth,
                minTableWidth
            )
        var remainingSpace = availableSpace - neededColumnWidth

        // Grow flexible columns to fill available horizontal space.
        if (totalFlex > 0 && remainingSpace > 0) {
            for (column in 0 until columnCount) {
                val spec = effectiveColumns[column].width
                if (spec.flexValue > 0) {
                    val roundedSpace = (remainingSpace * (spec.flexValue / totalFlex)).roundToInt()
                    totalFlex -= spec.flexValue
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

        val columnAlignment = Array(columnCount) { effectiveColumns[it].alignment }

        // Measure the remaining children and calculate row heights.
        val measuredRows = mutableListOf<DataTableMeasuredElement>()
        for (row in 0 until rowCount) {
            val isHeader = row == 0 || headerIndexes.contains(row - 1)
            val isFooter = footerIndexes.contains(row - 1)
            for (column in 0 until columnCount) {
                val placeable = placeables[row][column]
                if (placeable == null) {
                    placeables[row][column] = measurableAt(row, column).measure(
                        Constraints(minWidth = 0, maxWidth = columnWidths[column])
                    )
                }
            }
            val measuredRow = DataTableMeasuredRow(
                placeables = placeables[row],
                rowHeight = if (rowHeight.isSpecified) rowHeight.roundToPx() else null,
                key = RowKey(row),
                columnWidths = columnWidths,
                columnAlignment = columnAlignment,
                tableWidth = tableWidth,
                layoutDirection = layoutDirection,
                isHeader = isHeader,
                isFooter = isFooter,
                logger = logger,
                background = {
                    if (row == 0) {
                        Box(
                            Modifier
                                .background(headerBackgroundColor)
                                .fillMaxSize()
                        ) {
                            Box(Modifier.align(Alignment.BottomStart)) {
                                separator()
                            }
                        }
                    } else {
                        val rowData = tableScope.tableRows[row - 1]
                        val isBodyRow = !rowData.isHeader && !rowData.isFooter
                        val showSelected = selectable && isBodyRow && rowData.selected
                        val onSelectedChange = rowData.onSelectedChange
                        Box(
                            Modifier
                                .background(rowData.backgroundColor)
                                .then(
                                    if (showSelected && selectedRowColor.isSpecified) {
                                        Modifier.background(selectedRowColor)
                                    } else {
                                        Modifier
                                    }
                                )
                                .fillMaxSize()
                                .then(
                                    when {
                                        rowData.onClick != null -> Modifier.clickable { rowData.onClick?.invoke() }
                                        selectable && isBodyRow && onSelectedChange != null -> Modifier
                                            .semantics { contentDescription = SelectRowLabel }
                                            .toggleable(
                                                value = rowData.selected,
                                                role = Role.Checkbox,
                                                onValueChange = onSelectedChange,
                                            )
                                        else -> Modifier
                                    }
                                )
                        ) {
                            if (row < rowCount - 1) {
                                Box(Modifier.align(Alignment.BottomStart)) {
                                    separator()
                                }
                            }
                        }
                    }
                }
            )
            measuredRows.add(measuredRow)
        }

        if (footer != null) {
            val footerPlaceables = subcompose(SlotsEnum.Footer, footer)
                .map {
                    it.measure(
                        Constraints(
                            minWidth = max(
                                constraints.minWidth,
                                tableWidth
                            )
                        )
                    )
                }
                .toTypedArray()
            val footerRow = DataTableMeasuredSimple(
                placeables = footerPlaceables,
                key = SlotsEnum.FooterBackground,
                isHeader = false,
                isFooter = true,
                tableWidth = tableWidth,
                background = {
                    Box(
                        Modifier
                            .background(footerBackgroundColor)
                            .fillMaxSize()
                    )
                },
                logger = logger,
            )
            measuredRows.add(footerRow)
        }

        val totalHeight = measuredRows.sumOf { it.height }

        state.verticalScrollState.totalSize = totalHeight
        state.horizontalScrollState.totalSize = totalWidth

        val tableHeight = max(constraints.minHeight, totalHeight)

        val tableSize = constraints.constrain(IntSize(tableWidth, tableHeight))

        logger?.invoke("Data table size: $tableSize")

        state.verticalScrollState.viewportSize = tableSize.height
        state.horizontalScrollState.viewportSize = tableSize.width

        layout(tableSize.width, tableSize.height) {
            var offset = 0
            var headerOffset = 0
            var footerOffset = state.verticalScrollState.viewportSize
            val offsetX = -state.horizontalScrollState.offset
            // Place headers and footers first to get their measurements
            measuredRows.forEach { row ->
                if (row.isHeader) {
                    row.position(offsetX, headerOffset)
                    headerOffset += row.height
                    row.place(this@SubcomposeLayout, this, 0, state.verticalScrollState.viewportSize)
                } else if (row.isFooter) {
                    footerOffset -= row.height
                    row.position(offsetX, footerOffset)
                    row.place(this@SubcomposeLayout, this, 0, state.verticalScrollState.viewportSize)
                }
            }
            // Place headers and footers last
            measuredRows.forEach { row ->
                if (!row.isHeader && !row.isFooter) {
                    val y = offset - state.verticalScrollState.offset
                    offset += row.height
                    if (y > -row.height && y < state.verticalScrollState.viewportSize) {
                        row.position(offsetX, y + headerOffset)
                        row.place(this@SubcomposeLayout, this, upperBound = headerOffset, lowerBound = footerOffset)
                    }
                }
            }
        }
    }
}

private val SelectionColumn = DataColumn(
    alignment = Alignment.Center,
    width = TableColumnWidth.Wrap,
) { }

/** A body row that the user can select. */
private val TableRowScopeImpl.isSelectable: Boolean
    get() = !isHeader && !isFooter && onSelectedChange != null

/** Derives the header checkbox state from the rows the user can select. */
private fun DataTableScopeImpl.deriveSelectAllState(): ToggleableState {
    var anySelected = false
    var allSelected = true
    for (row in tableRows) {
        if (!row.isSelectable) continue
        if (row.selected) anySelected = true else allSelected = false
    }
    return when {
        !anySelected -> ToggleableState.Off
        allSelected -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
}

fun Dp.roundToPxOrInf(density: Density): Int {
    return if (isSpecified && isFinite) {
        with(density) {
            roundToPx()
        }
    } else {
        Int.MAX_VALUE
    }
}

/** Keeps the signature from before row selection was added, for binary compatibility. */
@Deprecated("Kept for binary compatibility.", level = DeprecationLevel.HIDDEN)
@Composable
fun BasicDataTable(
    columns: List<DataColumn>,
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
    sortColumnIndex: Int? = null,
    sortAscending: Boolean = true,
    logger: ((String) -> Unit)? = null,
    content: DataTableScope.() -> Unit,
) {
    BasicDataTable(
        columns = columns,
        modifier = modifier,
        state = state,
        separator = separator,
        headerHeight = headerHeight,
        rowHeight = rowHeight,
        contentPadding = contentPadding,
        headerBackgroundColor = headerBackgroundColor,
        footerBackgroundColor = footerBackgroundColor,
        footer = footer,
        cellContentProvider = cellContentProvider,
        sortColumnIndex = sortColumnIndex,
        sortAscending = sortAscending,
        logger = logger,
        content = content,
    )
}
