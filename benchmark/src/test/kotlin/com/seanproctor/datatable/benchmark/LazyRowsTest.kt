package com.seanproctor.datatable.benchmark

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.seanproctor.datatable.BasicDataTable
import com.seanproctor.datatable.BasicLazyDataTable
import com.seanproctor.datatable.DataColumn
import com.seanproctor.datatable.DataTableState
import com.seanproctor.datatable.LazyDataColumn
import com.seanproctor.datatable.LazyTableColumnWidth
import com.seanproctor.datatable.TableColumnWidth
import com.seanproctor.datatable.items
import com.seanproctor.datatable.material3.DataTable
import com.seanproctor.datatable.material3.LazyDataTable
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks that [LazyDataTable]/[BasicLazyDataTable] only compose rows in the viewport, that
 * [DataTable] still composes every row, and records first-frame times of ~800 x 7 tables.
 * Run with `./gradlew :benchmark:test`.
 */
class LazyRowsTest {

    private val rowCount = 800
    private val columnCount = 7
    private val records = sampleRecords(rowCount)

    /** Body rows that fit in the 800px scene: header 52px + 15 rows of 52px + a partial row. */
    private val maxExpectedLiveRows = SCENE_HEIGHT / 52 + 3

    /** Tracks which row indices currently have at least one composed cell. */
    private class LiveRows {
        val counts = HashMap<Int, Int>()
        var compositions = 0

        val rows: Set<Int> get() = counts.filterValues { it > 0 }.keys

        @Composable
        fun Track(row: Int) {
            DisposableEffect(row) {
                compositions++
                counts[row] = (counts[row] ?: 0) + 1
                onDispose { counts[row] = counts.getValue(row) - 1 }
            }
        }
    }

    @Composable
    private fun LazyMaterial3Table(state: DataTableState, live: LiveRows, widthMode: LazyWidthMode) {
        val columns = lazyBenchmarkColumns(columnCount, widthMode, Style.Material3, records, onSort = { _, _ -> })
        MaterialTheme {
            LazyDataTable(
                columns = columns,
                modifier = Modifier.fillMaxSize(),
                state = state,
                headerHeight = HEADER_HEIGHT,
                rowHeight = ROW_HEIGHT,
            ) {
                items(records, key = { it.id }) { record ->
                    onClick = { }
                    repeat(columnCount) { column ->
                        cell {
                            live.Track(record.id - 1)
                            CellText(Style.Material3, record.cellText(column))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun EagerMaterial3Table(state: DataTableState, live: LiveRows, widthMode: WidthMode) {
        val columns = benchmarkColumns(columnCount, widthMode, Style.Material3, onSort = { _, _ -> })
        MaterialTheme {
            DataTable(
                columns = columns,
                modifier = Modifier.fillMaxSize(),
                state = state,
                headerHeight = HEADER_HEIGHT,
                rowHeight = ROW_HEIGHT,
            ) {
                records.forEachIndexed { index, record ->
                    row {
                        onClick = { }
                        repeat(columnCount) { column ->
                            cell {
                                live.Track(index)
                                CellText(Style.Material3, record.cellText(column))
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun lazyTableComposesOnlyVisibleRows() {
        val state = DataTableState()
        val live = LiveRows()
        val scene = benchmarkScene { LazyMaterial3Table(state, live, LazyWidthMode.PerRow) }
        try {
            scene.renderFrame()
            println("LazyDataTable first frame: ${live.rows.size} of $rowCount rows composed, ${live.compositions} cell compositions")
            assertTrue(live.rows.size <= maxExpectedLiveRows, "composed ${live.rows.size} rows")
            assertTrue(0 in live.rows)

            // Column header row (rowHeight applies to it too, as in DataTable) + every body row.
            assertEquals(52 * (rowCount + 1), state.verticalScrollState.totalSize)
            assertEquals(SCENE_HEIGHT, state.verticalScrollState.viewportSize)

            // Scroll to the very end.
            state.verticalScrollState.dispatchRawDelta(-1_000_000f)
            scene.renderFrame(FRAME_NANOS)
            val scroll = state.verticalScrollState
            assertEquals(scroll.totalSize - scroll.viewportSize, scroll.offset)
            println("After scrolling to the end: rows ${live.rows.min()}..${live.rows.max()} composed")
            assertTrue(rowCount - 1 in live.rows, "last row not composed")
            assertTrue(0 !in live.rows, "first row was not disposed: ${live.rows.sorted()}")
            assertTrue(live.rows.size <= maxExpectedLiveRows, "composed ${live.rows.size} rows")

            // Scroll back up a few rows at a time: composition stays bounded.
            repeat(50) { frame ->
                state.verticalScrollState.dispatchRawDelta(ROW_HEIGHT_PX * 3)
                scene.renderFrame(FRAME_NANOS * (frame + 2))
                assertTrue(live.rows.size <= maxExpectedLiveRows, "composed ${live.rows.size} rows")
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun dataTableStillComposesEveryRow() {
        val live = LiveRows()
        val scene = benchmarkScene { EagerMaterial3Table(DataTableState(), live, WidthMode.Flex) }
        try {
            scene.renderFrame()
            println("DataTable (unchanged): ${live.rows.size} of $rowCount rows composed")
            assertEquals(rowCount, live.rows.size)
        } finally {
            scene.close()
        }
    }

    /** A PerRow column ends up as wide as a Wrap column of the eager table, without composing the widest row. */
    @Test
    fun perRowWidthMatchesWrap() {
        val texts = List(rowCount) { if (it == 700) "a much, much longer cell text in row 700" else "row $it" }
        val textWidths = TextWidths(TextStyle.Default)
        // The second column's header starts where the first column ends (+ padding).
        var lazyHeaderWidth = 0
        var eagerHeaderWidth = 0
        val live = LiveRows()
        fun header(onX: (Int) -> Unit): @Composable () -> Unit = {
            Box(Modifier.onGloballyPositioned { onX(it.positionInRoot().x.toInt()) }) { BasicText("rest") }
        }

        val lazyScene = benchmarkScene {
            BasicLazyDataTable(
                columns = listOf(
                    LazyDataColumn(width = LazyTableColumnWidth.PerRow { textWidths.of(texts[it]) }) { BasicText("H") },
                    LazyDataColumn(width = LazyTableColumnWidth.Flex(1f), header = header { lazyHeaderWidth = it }),
                ),
                modifier = Modifier.fillMaxSize(),
                rowHeight = ROW_HEIGHT,
            ) {
                rows(rowCount) { index ->
                    cell {
                        live.Track(index)
                        BasicText(texts[index])
                    }
                    cell { }
                }
            }
        }
        val eagerScene = benchmarkScene {
            BasicDataTable(
                columns = listOf(
                    DataColumn(width = TableColumnWidth.Wrap) { BasicText("H") },
                    DataColumn(width = TableColumnWidth.Flex(1f), header = header { eagerHeaderWidth = it }),
                ),
                modifier = Modifier.fillMaxSize(),
                rowHeight = ROW_HEIGHT,
            ) {
                texts.forEach { text ->
                    row {
                        cell { BasicText(text) }
                        cell { }
                    }
                }
            }
        }
        try {
            lazyScene.renderFrame()
            eagerScene.renderFrame()
            println("Next column starts at $lazyHeaderWidth px after PerRow, $eagerHeaderWidth px after Wrap")
            assertTrue(700 !in live.rows, "row 700 should not be composed")
            assertTrue(lazyHeaderWidth > 200, "column did not fit the long row: $lazyHeaderWidth")
            assertTrue(abs(lazyHeaderWidth - eagerHeaderWidth) <= 1, "$lazyHeaderWidth vs $eagerHeaderWidth")
        } finally {
            lazyScene.close()
            eagerScene.close()
        }
    }

    /** With a key, PerRow widths are recomputed when the key changes, not when a new PerRow is created. */
    @Test
    fun perRowKeyControlsRecomputation() {
        var calls = 0
        var tick by mutableIntStateOf(0)
        var texts by mutableStateOf(List(100) { "row $it" })
        val textWidths = TextWidths(TextStyle.Default)
        var nextColumnX = 0
        val scene = benchmarkScene {
            tick // read so that changing it recomposes the table with a new PerRow instance
            val data = texts
            BasicLazyDataTable(
                columns = listOf(
                    LazyDataColumn(
                        width = LazyTableColumnWidth.PerRow(key = data) {
                            calls++
                            textWidths.of(data[it])
                        }
                    ) { BasicText("H") },
                    LazyDataColumn(width = LazyTableColumnWidth.Flex(1f)) {
                        Box(Modifier.onGloballyPositioned { nextColumnX = it.positionInRoot().x.toInt() }) {
                            BasicText("rest")
                        }
                    },
                ),
                modifier = Modifier.fillMaxSize(),
                rowHeight = ROW_HEIGHT,
            ) {
                rows(data.size) { index ->
                    cell { BasicText(data[index]) }
                    cell { }
                }
            }
        }
        try {
            scene.renderFrame()
            assertEquals(100, calls)
            val narrowX = nextColumnX

            // New PerRow instance, same key: cached.
            tick++
            scene.renderFrame(FRAME_NANOS)
            assertEquals(100, calls)

            // Same row count, different data (new key): recomputed and the column widens.
            texts = texts.mapIndexed { i, t -> if (i == 50) "a considerably longer text for row fifty" else t }
            scene.renderFrame(FRAME_NANOS * 2)
            assertEquals(200, calls)
            assertTrue(nextColumnX > narrowX + 100, "column did not widen: $narrowX -> $nextColumnX")
        } finally {
            scene.close()
        }
    }

    @Test
    fun variableRowHeights() {
        val state = DataTableState()
        val live = LiveRows()
        // Rows alternate between 30px and 90px tall (average 60px).
        fun heightOf(row: Int) = if (row % 2 == 0) 30 else 90
        val scene = benchmarkScene {
            BasicLazyDataTable(
                columns = List(3) { LazyDataColumn { BasicText("Header $it") } },
                modifier = Modifier.fillMaxSize(),
                state = state,
            ) {
                rows(rowCount) { index ->
                    repeat(3) { column ->
                        cell {
                            live.Track(index)
                            Box(Modifier.height(heightOf(index).dp)) { BasicText("r$index c$column") }
                        }
                    }
                }
            }
        }
        try {
            scene.renderFrame()
            println("Variable heights: ${live.rows.size} rows composed, estimated total ${state.verticalScrollState.totalSize}")
            assertTrue(live.rows.size <= SCENE_HEIGHT / 30 + 3, "composed ${live.rows.size} rows")
            assertTrue(state.verticalScrollState.totalSize > SCENE_HEIGHT)

            // Walk to the end in viewport-sized steps; every frame must stay bounded.
            var frame = 1L
            while (state.verticalScrollState.canScrollBackward) {
                state.verticalScrollState.dispatchRawDelta(-SCENE_HEIGHT.toFloat())
                scene.renderFrame(FRAME_NANOS * frame++)
                assertTrue(live.rows.size <= SCENE_HEIGHT / 30 + 3, "composed ${live.rows.size} rows")
                check(frame < 10_000)
            }
            assertTrue(rowCount - 1 in live.rows, "last row not composed")
            // The walk measured every row, so the extent is exact: body + the text-height header.
            val exact = (0 until rowCount).sumOf { heightOf(it) }
            val total = state.verticalScrollState.totalSize
            assertTrue(total - exact in 1..40, "total $total, body $exact")
            assertEquals(total - state.verticalScrollState.viewportSize, state.verticalScrollState.offset)
        } finally {
            scene.close()
        }
    }

    /** Measured heights follow their row (by key) when rows are reordered. */
    @Test
    fun rowHeightsFollowKeysAcrossReorder() {
        val state = DataTableState()
        val live = LiveRows()
        // ids 0..399 are 30px tall, ids 400..799 are 90px tall.
        fun heightOf(id: Int) = if (id < 400) 30 else 90
        var ids by mutableStateOf(List(rowCount) { it })
        val scene = benchmarkScene {
            val order = ids
            BasicLazyDataTable(
                columns = listOf(LazyDataColumn { BasicText("Header") }),
                modifier = Modifier.fillMaxSize(),
                state = state,
            ) {
                rows(order.size, key = { order[it] }) { index ->
                    val id = order[index]
                    cell {
                        live.Track(id)
                        Box(Modifier.height(heightOf(id).dp)) { BasicText("id $id") }
                    }
                }
            }
        }
        try {
            // Measure every row in the original order.
            var frame = 0L
            scene.renderFrame(frame++)
            while (state.verticalScrollState.canScrollBackward) {
                state.verticalScrollState.dispatchRawDelta(-SCENE_HEIGHT.toFloat())
                scene.renderFrame(FRAME_NANOS * frame++)
            }

            // Reverse the rows, then scroll to body offset 36,000 = 400 rows of 90px: the row at
            // the top must be the 401st in the new order, id 399.
            ids = ids.reversed()
            scene.renderFrame(FRAME_NANOS * frame++)
            state.verticalScrollState.dispatchRawDelta(1_000_000f)
            scene.renderFrame(FRAME_NANOS * frame++)
            state.verticalScrollState.dispatchRawDelta(-36_000f)
            scene.renderFrame(FRAME_NANOS * frame++)
            assertEquals(36_000, state.verticalScrollState.offset)
            println("After reorder at offset 36000: ids ${live.rows.sorted()}")
            assertTrue(399 in live.rows && 400 !in live.rows, "expected id 399 at the top: ${live.rows.sorted()}")
            assertTrue(live.rows.all { it <= 399 }, "${live.rows.sorted()}")
        } finally {
            scene.close()
        }
    }

    @Test
    fun firstFrameTime() {
        val cases = listOf<Pair<String, @Composable () -> Unit>>(
            "DataTable, Mixed widths" to { EagerMaterial3Table(DataTableState(), LiveRows(), WidthMode.Mixed) },
            "DataTable, Fixed widths" to { EagerMaterial3Table(DataTableState(), LiveRows(), WidthMode.Fixed) },
            "LazyDataTable, Fixed+Flex widths" to { LazyMaterial3Table(DataTableState(), LiveRows(), LazyWidthMode.FixedFlex) },
            "LazyDataTable, Fixed+PerRow widths" to { LazyMaterial3Table(DataTableState(), LiveRows(), LazyWidthMode.PerRow) },
        )
        // Warm up every case before sampling any, so the JIT and font caches favor none of them.
        repeat(5) { cases.forEach { (_, content) -> coldFrameMillis(content) } }
        // Rotate the order each round so no case always runs first or right after the same case.
        val samples = cases.associate { it.first to mutableListOf<Double>() }
        repeat(10) { round ->
            val order = cases.indices.map { (it + round) % cases.size }
            order.forEach { i ->
                val (label, content) = cases[i]
                samples.getValue(label) += coldFrameMillis(content)
            }
            println("Round $round order: ${order.joinToString { cases[it].first }}")
        }
        samples.forEach { (label, raw) ->
            val sorted = raw.sorted()
            println(
                "First frame, $rowCount x $columnCount Material3, $label: " +
                    "median %.1f ms, min %.1f ms, raw %s".format(
                        sorted[sorted.size / 2],
                        sorted.first(),
                        raw.joinToString { "%.1f".format(it) },
                    )
            )
        }
    }

    private fun coldFrameMillis(content: @Composable () -> Unit): Double {
        val scene = benchmarkScene(content)
        try {
            val start = System.nanoTime()
            scene.renderFrame()
            return (System.nanoTime() - start) / 1e6
        } finally {
            scene.close()
        }
    }
}
