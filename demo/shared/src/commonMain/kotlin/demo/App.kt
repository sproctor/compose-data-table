package com.seanproctor.datatable.demo

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.ParagraphIntrinsics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.resolveDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.seanproctor.datatable.DataColumn
import com.seanproctor.datatable.DataTableScope
import com.seanproctor.datatable.DataTableState
import com.seanproctor.datatable.LazyDataColumn
import com.seanproctor.datatable.LazyTableColumnWidth
import com.seanproctor.datatable.TableColumnWidth
import com.seanproctor.datatable.itemsIndexed
import com.seanproctor.datatable.material3.DataTable
import com.seanproctor.datatable.material3.LazyDataTable
import com.seanproctor.datatable.material3.PaginatedDataTable
import com.seanproctor.datatable.paging.PageSize
import com.seanproctor.datatable.paging.rememberPaginatedDataTableState
import io.github.oikvpqya.compose.fastscroller.HorizontalScrollbar
import io.github.oikvpqya.compose.fastscroller.VerticalScrollbar
import io.github.oikvpqya.compose.fastscroller.material3.defaultMaterialScrollbarStyle
import kotlin.math.ceil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(onRowClick: (Int) -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column {
            var selectedIndex by remember { mutableStateOf(0) }
            PrimaryTabRow(
                selectedTabIndex = selectedIndex
            ) {
                val titles = listOf("Normal", "Paginated", "Lazy")
                titles.forEachIndexed { index, title ->
                    Tab(
                        selected = index == selectedIndex,
                        onClick = { selectedIndex = index },
                        text = { Text(text = title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
            val rowData = (0 until 30).map { index ->
                DemoData(index + 1f, "index: $index")
            }
            println("rowData: $rowData")
            var sortColumnIndex by remember { mutableStateOf<Int?>(null) }
            var sortAscending by remember { mutableStateOf(true) }
            var selection by remember { mutableStateOf(emptySet<DemoData>()) }
            val toggleSelection: (DemoData, Boolean) -> Unit = { data, isSelected ->
                selection = if (isSelected) selection + data else selection - data
            }

            val sortedData = when (sortColumnIndex) {
                null -> rowData
                0 -> if (sortAscending) rowData.sortedBy { it.text } else rowData.sortedByDescending { it.text }
                1 -> if (sortAscending) rowData.sortedBy { it.value } else rowData.sortedByDescending { it.value }
                else -> throw IllegalStateException("Invalid column index")
            }

            val columns = listOf(
                DataColumn(
                    //width = TableColumnWidth.Wrap,
                    onSort = { index, ascending ->
                        sortColumnIndex = index
                        sortAscending = ascending
                    }
                ) {
                    Text("Column1")
                },
                DataColumn(
                    alignment = Alignment.CenterEnd,
                    isSortIconTrailing = false,
                    onSort = { index, ascending ->
                        sortColumnIndex = index
                        sortAscending = ascending
                    }
                ) {
                    Text("Column2")
                }
            )

            val colorEven = MaterialTheme.colorScheme.surfaceBright
            val colorOdd = MaterialTheme.colorScheme.surfaceDim
            val scrollState = remember(selectedIndex) { DataTableState() }
            when (selectedIndex) {
                0 -> {
                    Box {
                        DataTable(
                            columns = columns,
                            state = scrollState,
                            sortColumnIndex = sortColumnIndex,
                            sortAscending = sortAscending,
                            selectable = true,
                            onSelectAllChange = { selection = if (it) sortedData.toSet() else emptySet() },
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            footer = {
                                Box {
                                    Text(
                                        modifier = Modifier.align(Alignment.CenterEnd),
                                        text = "${selection.size} selected",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }
                            }
                        ) {
                            generateTable(
                                colorEven = colorEven,
                                colorOdd = colorOdd,
                                data = sortedData,
                                selection = selection,
                                toggleSelection = toggleSelection,
                                onRowClick = onRowClick,
                            )
                        }
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(scrollState.verticalScrollState),
                            style = defaultMaterialScrollbarStyle(),
                            modifier = Modifier.fillMaxHeight().align(Alignment.CenterEnd),
                        )
                        HorizontalScrollbar(
                            adapter = rememberScrollbarAdapter(scrollState.horizontalScrollState),
                            style = defaultMaterialScrollbarStyle(),
                            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                        )
                    }
                }
                1 -> {
                    PaginatedDataTable(
                        columns = columns,
                        state = rememberPaginatedDataTableState(count = sortedData.size, pageSize = PageSize.FitHeight),
                        sortColumnIndex = sortColumnIndex,
                        sortAscending = sortAscending,
                        selectable = true,
                        // Selection spans pages, so the header reflects the whole data set.
                        selectAllState = when (selection.size) {
                            0 -> ToggleableState.Off
                            sortedData.size -> ToggleableState.On
                            else -> ToggleableState.Indeterminate
                        },
                        onSelectAllChange = { selection = if (it) sortedData.toSet() else emptySet() },
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        logger = { println(it) }
                    ) { fromIndex, toIndex ->
                        val subset = sortedData.subList(fromIndex, toIndex)
                        subset.forEachIndexed { index, rowData ->
                            row {
                                onClick = { onRowClick(fromIndex + index) }
                                backgroundColor = if (index % 2 == 0) colorEven else colorOdd
                                selected = rowData in selection
                                onSelectedChange = { toggleSelection(rowData, it) }
                                cell {
                                    Text(rowData.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                cell {
                                    Text(rowData.value.toString())
                                }
                            }
                        }
                    }
                }
                2 -> {
                    LazyTableDemo(scrollState, colorEven, colorOdd, onRowClick)
                }
            }
        }
    }
}

/** 10,000 rows; only the visible ones are composed. The text column fits its widest row via PerRow. */
@Composable
private fun LazyTableDemo(
    scrollState: DataTableState,
    colorEven: Color,
    colorOdd: Color,
    onRowClick: (Int) -> Unit,
) {
    var sortAscending by remember { mutableStateOf(true) }
    val data = remember(sortAscending) {
        val rows = (0 until 10_000).map { DemoData(it + 1f, "item ${"#".repeat(it % 17)} $it") }
        if (sortAscending) rows.sortedBy { it.text } else rows.sortedByDescending { it.text }
    }
    // PerRow gets only the row index; the caller measures the text, and keys on whatever the
    // result depends on.
    val textStyle = MaterialTheme.typography.bodyMedium
    val density = LocalDensity.current
    val fontFamilyResolver = LocalFontFamilyResolver.current
    val columns = remember(data, textStyle, density, fontFamilyResolver) {
        listOf(
            LazyDataColumn(
                width = LazyTableColumnWidth.PerRow(key = listOf(data, textStyle, density, fontFamilyResolver)) { index ->
                    singleLineTextWidth(data[index].text, textStyle, density, fontFamilyResolver)
                },
                onSort = { _, ascending -> sortAscending = ascending },
            ) {
                Text("Text (fits widest row)")
            },
            LazyDataColumn(
                alignment = Alignment.CenterEnd,
                width = LazyTableColumnWidth.Fixed(120.dp),
            ) {
                Text("Value")
            },
            LazyDataColumn(width = LazyTableColumnWidth.Flex(1f)) {
                Text("Flex")
            },
        )
    }
    Box {
        LazyDataTable(
            columns = columns,
            state = scrollState,
            sortColumnIndex = 0,
            sortAscending = sortAscending,
            modifier = Modifier.fillMaxSize().padding(16.dp),
            footer = {
                Text("${data.size} rows", style = MaterialTheme.typography.titleLarge)
            },
        ) {
            headerRow {
                backgroundColor = colorOdd
                cell { Text("Sticky header row") }
                cell { }
                cell { }
            }
            itemsIndexed(data, key = { _, row -> row.value }) { index, row ->
                backgroundColor = if (index % 2 == 0) colorEven else colorOdd
                onClick = { onRowClick(index) }
                cell { Text(row.text, maxLines = 1) }
                cell { Text(row.value.toString()) }
                cell { }
            }
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(scrollState.verticalScrollState),
            style = defaultMaterialScrollbarStyle(),
            modifier = Modifier.fillMaxHeight().align(Alignment.CenterEnd),
        )
    }
}

/** Width of [text] on one line. Shaping only (no layout), so it's cheap enough to run per row. */
private fun singleLineTextWidth(
    text: String,
    style: TextStyle,
    density: Density,
    fontFamilyResolver: FontFamily.Resolver,
): Dp {
    val intrinsics = ParagraphIntrinsics(
        text = text,
        style = resolveDefaults(style, LayoutDirection.Ltr),
        annotations = emptyList(),
        density = density,
        fontFamilyResolver = fontFamilyResolver,
        placeholders = emptyList(),
        softWrap = false,
    )
    return with(density) { ceil(intrinsics.maxIntrinsicWidth).toDp() }
}

private fun DataTableScope.generateTable(
    colorEven: Color,
    colorOdd: Color,
    data: List<DemoData>,
    selection: Set<DemoData>,
    toggleSelection: (DemoData, Boolean) -> Unit,
    onRowClick: (Int) -> Unit,
) {
    data.forEachIndexed { index, rowData ->
        row {
            backgroundColor = if (index % 2 == 0) colorEven else colorOdd
            // No onClick, so clicking the row toggles its selection.
            selected = rowData in selection
            onSelectedChange = {
                toggleSelection(rowData, it)
                onRowClick(index)
            }
            cell {
                Text(rowData.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            cell {
                Text(rowData.value.toString())
            }
        }
    }
}

data class DemoData(val value: Float, val text: String)
