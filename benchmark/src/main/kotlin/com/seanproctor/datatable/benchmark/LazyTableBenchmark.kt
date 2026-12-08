package com.seanproctor.datatable.benchmark

import androidx.compose.ui.ImageComposeScene
import com.seanproctor.datatable.DataTableState
import com.seanproctor.datatable.LazyDataColumn
import java.util.concurrent.TimeUnit
import org.openjdk.jmh.annotations.Benchmark
import org.openjdk.jmh.annotations.BenchmarkMode
import org.openjdk.jmh.annotations.Mode
import org.openjdk.jmh.annotations.OutputTimeUnit
import org.openjdk.jmh.annotations.Param
import org.openjdk.jmh.annotations.Scope
import org.openjdk.jmh.annotations.Setup
import org.openjdk.jmh.annotations.State
import org.openjdk.jmh.annotations.TearDown

/**
 * First frame of [com.seanproctor.datatable.BasicLazyDataTable] / `LazyDataTable`, which
 * compose only the rows in the viewport. Compare with [FirstFrameBenchmark] (the eager table) at
 * the same row and column counts. `PerRow` adds the cost of measuring every row's text for the
 * content-fit columns.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
class LazyFirstFrameBenchmark {

    @Param("10", "100", "1000")
    var rows: Int = 0

    @Param("8")
    var columns: Int = 0

    @Param("Basic", "Material3")
    lateinit var style: Style

    @Param("FixedFlex", "PerRow")
    lateinit var widthMode: LazyWidthMode

    private lateinit var records: List<Record>
    private lateinit var columnDefinitions: List<LazyDataColumn>

    @Setup
    fun setup() {
        records = sampleRecords(rows)
        columnDefinitions = lazyBenchmarkColumns(columns, widthMode, style, records, onSort = { _, _ -> })
    }

    @Benchmark
    fun firstFrame() {
        val state = DataTableState()
        val scene = benchmarkScene {
            LazyBenchmarkTable(style, columnDefinitions, state) {
                lazyBenchmarkRows(records, columns, style)
            }
        }
        try {
            scene.renderFrame()
        } finally {
            scene.close()
        }
    }
}

/**
 * Per-frame cost of scrolling a lazy table by one row. Each frame composes the row scrolling in
 * and disposes the one scrolling out. Compare with [ScrollBenchmark.verticalScrollFrame].
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
class LazyScrollBenchmark {

    @Param("100", "1000")
    var rows: Int = 0

    @Param("Basic", "Material3")
    lateinit var style: Style

    private val columns = 8

    private lateinit var scene: ImageComposeScene
    private lateinit var state: DataTableState
    private var frame = 0L
    private var direction = 1

    @Setup
    fun setup() {
        val records = sampleRecords(rows)
        val columnDefinitions = lazyBenchmarkColumns(columns, LazyWidthMode.FixedFlex, style, records)
        state = DataTableState()
        scene = benchmarkScene {
            LazyBenchmarkTable(style, columnDefinitions, state) {
                lazyBenchmarkRows(records, columns, style)
            }
        }
        scene.renderFrame(nextFrameTime())
        state.verticalScrollState.dispatchRawDelta(-ROW_HEIGHT_PX)
        scene.renderFrame(nextFrameTime())
        check(state.verticalScrollState.offset > 0) { "vertical scroll had no effect" }
    }

    @TearDown
    fun tearDown() {
        scene.close()
    }

    @Benchmark
    fun verticalScrollFrame() {
        val scroll = state.verticalScrollState
        direction = when {
            direction > 0 && !scroll.canScrollBackward -> -1
            direction < 0 && !scroll.canScrollForward -> 1
            else -> direction
        }
        scroll.dispatchRawDelta(-ROW_HEIGHT_PX * direction)
        scene.renderFrame(nextFrameTime())
    }

    private fun nextFrameTime(): Long = ++frame * FRAME_NANOS
}
