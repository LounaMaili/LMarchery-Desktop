package com.lmarchery.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformRootForTest
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lmarchery.core.export.ArchiveV4JsonCodec
import com.lmarchery.core.model.target.TargetZone
import com.lmarchery.core.scoring.fixtures.ClassicTargetFixtures
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy.INCLUDE_MISSES
import com.lmarchery.core.scoring.grouping.GroupingUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalComposeUiApi::class)
class VisualRenderingTest {
    @Test fun `headless target renders archived ring colors and exact circular dimensions`(): Unit = runBlocking {
        val target = ClassicTargetFixtures.classic40
        val scene = ImageComposeScene(400, 300, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme { TargetPlot(target, emptyList(), emptySet(), null, false, 1.2f, Modifier.fillMaxSize()) }
        }
        try {
            val image = render(scene, "target-rings")
            val centerColor = target.zones.minBy { it.outerRadiusNormalized }.colorHex!!.removePrefix("#").toLong(16).toInt() or (0xff shl 24)
            assertEquals(centerColor, image.getRGB(200, 150))
            // Radius = 125 px, outer white zone at 0.95 radius, matching x/y scales.
            assertEquals(image.getRGB(318, 150), image.getRGB(200, 268))
            assertNotEquals(image.getRGB(200, 150), image.getRGB(318, 150))
            assertNotEquals(image.getRGB(318, 150), image.getRGB(335, 150))
        } finally { scene.close() }
    }

    @Test fun `headless canvas click selects an impact and emits a readable inspection`(): Unit = runBlocking {
        val analysis = analyzeSession(SessionSource.Configured(syntheticV4().sessions.first()))
        val end = analysis.ends.first()
        var selected: String? = null
        val scene = ImageComposeScene(400, 400, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme {
                TargetPlot(end.configuration.targetType, end.end.impacts, emptySet(), null, false, 1.2f,
                    Modifier.fillMaxSize()) { selected = it }
            }
        }
        try {
            render(scene, "target-impacts")
            scene.sendPointerEvent(PointerEventType.Press, Offset(200f, 200f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(200f, 200f))
            frame(scene).close()
            assertEquals(end.end.impacts.first().uuid, selected)
        } finally { scene.close() }
        val inspection = ImageComposeScene(900, 1150, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme { Column { EndInspection(end) } }
        }
        try {
            render(inspection, "inspection")
            tap(inspection, 494f, 338f)
            render(inspection, "inspection-correction")
        } finally { inspection.close() }
        val narrow = ImageComposeScene(450, 1200, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme { Column { EndInspection(analysis.ends[1]) } }
        }
        try {
            render(narrow, "inspection-narrow")
            tap(narrow, 225f, 386f)
            render(narrow, "inspection-narrow-cancelled")
        } finally { narrow.close() }
        var selectedEnd: String? = null
        val progress = ImageComposeScene(900, 650, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme { ProgressPanel(analysis) { selectedEnd = it } }
        }
        try {
            render(progress, "progression")
            tap(progress, 60f, 250f)
            assertEquals(analysis.ends.first().end.uuid, selectedEnd)
            tap(progress, 220f, 65f)
            render(progress, "progression-provisoire")
            tap(progress, 60f, 250f)
            assertEquals(analysis.ends[1].end.uuid, selectedEnd)
        } finally { progress.close() }
    }

    @Test fun `custom profile renders its own radii and colors without a classic target template`(): Unit = runBlocking {
        val custom = ClassicTargetFixtures.classic40.copy(isBuiltIn = false, maxScore = 42, minScore = 3,
            xRingEnabled = false, innerTenRadiusNormalized = 0f,
            zones = listOf(TargetZone(42, 0f, .6f, "custom", "#00FF00"), TargetZone(3, .6f, 1f, "custom", "#0022FF")))
        val scene = ImageComposeScene(240, 240, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme { TargetPlot(custom, emptyList(), emptySet(), null, false, 1.2f, Modifier.fillMaxSize()) }
        }
        try {
            val image = render(scene, "target-custom")
            assertEquals(0xff00ff00.toInt(), image.getRGB(170, 120))
            assertEquals(0xff0022ff.toInt(), image.getRGB(200, 120))
        } finally { scene.close() }
    }

    @Test fun `long progression reaches the last end using its mouse navigation`(): Unit = runBlocking {
        val session = recipeArchive().sessions.single { it.ends.size == 72 }
        val analysis = analyzeSession(SessionSource.Configured(session))
        var selected: String? = null
        val scene = ImageComposeScene(900, 650, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme { ProgressPanel(analysis) { selected = it } }
        }
        try {
            render(scene, "progression-longue")
            tap(scene, 308f, 374f)
            render(scene, "progression-longue-fin")
            tap(scene, 835f, 280f)
            assertEquals(session.ends.last().uuid, selected)
        } finally { scene.close() }
    }

    @Test fun `comparison opens the exact archived end from either side of the progression`(): Unit = runBlocking {
        val archive = recipeArchive()
        val left = analyzeSession(SessionSource.Configured(archive.sessions.first()))
        val right = analyzeSession(SessionSource.Configured(archive.sessions.last()))
        val group = compareSessions(left, right).groups.single()
        var selected: Pair<ComparisonSeat, String>? = null
        val scene = ImageComposeScene(900, 430, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme { ComparisonProgression(group) { session, end -> selected = session to end } }
        }
        try {
            render(scene, "comparaison-progression")
            tap(scene, 68f, 140f)
            assertEquals(ComparisonSeat.A to left.ends.first().end.uuid, selected)
            tap(scene, 68f, 225f)
            assertEquals(ComparisonSeat.B to right.ends.first().end.uuid, selected)
        } finally { scene.close() }
    }

    @Test fun `grouping overlay renders a separate centroid and mean radius while impacts stay clickable`(): Unit = runBlocking {
        val analysis = analyzeSession(SessionSource.Configured(syntheticV4().sessions.first()))
        val end = analysis.ends.first()
        val grouping = analysis.groupings(INCLUDE_MISSES).byEnd.getValue(end.end.uuid)
        var radius by mutableStateOf(false)
        var selected: String? = null
        val scene = ImageComposeScene(400, 400, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme {
                TargetPlot(end.configuration.targetType, end.end.impacts, emptySet(), null, false, 1.2f,
                    Modifier.fillMaxSize(), grouping.normalized, radius) { selected = it }
            }
        }
        try {
            val baseline = render(scene, "groupement-centre")
            val ink = 0xff006c60.toInt()
            assertEquals(ink, baseline.getRGB(275, 180))
            radius = true
            val extended = render(scene, "groupement-rayon")
            assertTrue((120..132).any { y -> (268..282).any { x ->
                extended.getRGB(x, y) == ink && baseline.getRGB(x, y) != ink
            } })
            tap(scene, 200f, 200f)
            assertEquals(end.end.impacts.first().uuid, selected)
            tap(scene, 242f, 200f)
            assertEquals(end.end.impacts[1].uuid, selected)
            tap(scene, 275f, 180f)
            assertEquals(end.end.impacts[1].uuid, selected)
        } finally { scene.close() }
    }

    @Test fun `cross archive grouping cards open their own seat even when end UUIDs match`(): Unit = runBlocking {
        val recipe = recipeArchive()
        val left = analyzeSession(SessionSource.Configured(recipe.sessions.first()))
        val right = analyzeSession(SessionSource.Configured(crossArchive(recipe).sessions.first()))
        val groups = compareGroupings(left.groupings(INCLUDE_MISSES), right.groupings(INCLUDE_MISSES), left.sessionConfiguration)
        val id = left.ends.first().end.uuid
        assertEquals(id, right.ends.first().end.uuid)
        var selected: Pair<ComparisonSeat, String>? = null
        val scene = ImageComposeScene(840, 620, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme {
                GroupingComparisonPanel(groups, GroupingDisplay(), {}) { seat, end -> selected = seat to end }
            }
        }
        try {
            render(scene, "groupement-comparaison")
            tap(scene, 64f, 284f)
            assertEquals(ComparisonSeat.A to id, selected)
            tap(scene, 64f, 405f)
            assertEquals(ComparisonSeat.B to id, selected)
        } finally { scene.close() }
    }

    @Test fun `explorer runs only on request and opens the selected archived end`(@TempDir temporary: Path): Unit = runBlocking {
        val document = recipeArchive()
        val bytes = ArchiveV4JsonCodec().encode(document)
        val path = Files.write(temporary.resolve("explorer-test.lmarchery.json"), bytes)
        val archive = assertIs<OpenArchiveResult.Opened>(ArchiveReader().open(path)).archive
        val catalog = ExplorerCatalog(archive, null)
        val session = catalog.sessions.single { it.entry.header.uuid == document.sessions.first().uuid }
        val end = session.ends[1]
        val state = ExplorerViewState().apply {
            this.catalog = catalog
            selections = mapOf(session to ExplorerEndSelection.Individual(setOf(end.end.uuid)))
        }
        var opened: ExplorerEnd? = null
        val scene = ImageComposeScene(900, 960, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme { ExplorerScreen(archive, null, state) { row, _ -> opened = row } }
        }
        try {
            render(scene, "explorateur-selection")
            assertNull(state.applied)
            tap(scene, 85f, 514f)
            withTimeout(10_000L) {
                while (state.applied == null) {
                    delay(10)
                    frame(scene).close()
                }
            }
            render(scene, "explorateur-resultats")
            assertSame(end, state.applied?.result?.series?.single()?.rows?.single()?.origin)
            tap(scene, 90f, 730f)
            render(scene, "explorateur-mesure")
            tap(scene, 260f, 380f)
            assertSame(end, opened)
            assertContentEquals(bytes, Files.readAllBytes(path))
        } finally { scene.close() }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun `heatmap renders shared cells and recorded positions with separate modes`(@TempDir temporary: Path): Unit = runBlocking {
        val bytes = ArchiveV4JsonCodec().encode(recipeArchive())
        val archive = assertIs<OpenArchiveResult.Opened>(
            ArchiveReader().open(Files.write(temporary.resolve("heatmap.json"), bytes)),
        ).archive
        val catalog = ExplorerCatalog(archive, null)
        val session = catalog.sessions.single { it.entry.header.title.contains("mixte") }
        val query = ExplorerQuery(ExplorerFilters(), mapOf(session to ExplorerEndSelection.Individual(
            setOf(session.ends.first().end.uuid))), INCLUDE_MISSES)
        val result = exploreStatistics(catalog, query)
        val series = result.series.single()
        val group = series.archives.getValue(ArchiveSlot.A)
        val spatial = result.spatialGrids(8).getValue(series.scope).getValue(ArchiveSlot.A)
        val field = HeatmapField(spatial, HeatmapMetric.COUNT)
        var mode by mutableStateOf(HeatmapMode.CELLS)
        var palette by mutableStateOf(HeatmapPalette.BLUE)
        var cellIndex by mutableStateOf<HeatmapCellIndex?>(null)
        val scene = ImageComposeScene(400, 460, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme {
                Column {
                    HeatmapPlot(series.scope.configuration.targetType, group.points, field, mode, 1.0,
                        palette, 1.2f, cellIndex, { cellIndex = it }, Modifier.size(400.dp))
                }
            }
        }
        try {
            val cells = render(scene, "heatmap-cellules")
            assertEquals(0xff112e56.toInt(), cells.getRGB(220, 220))
            val outside = cells.getRGB(383, 200)
            mode = HeatmapMode.BOTH
            val combined = render(scene, "heatmap-impacts-cellules")
            assertEquals(cells.getRGB(220, 220), combined.getRGB(220, 220))
            assertEquals(0xff152832.toInt(), combined.getRGB(242, 200))
            assertNotEquals(outside, combined.getRGB(383, 200))
            mode = HeatmapMode.IMPACTS
            val actual = render(scene, "heatmap-impacts")
            assertNotEquals(cells.getRGB(220, 220), actual.getRGB(220, 220))
            assertEquals(combined.getRGB(383, 200), actual.getRGB(383, 200))
            mode = HeatmapMode.CELLS
            palette = HeatmapPalette.VIOLET
            val violet = render(scene, "heatmap-palette-violette")
            assertEquals(0xff36134b.toInt(), violet.getRGB(220, 220))
            tap(scene, 220f, 220f)
            val selected = render(scene, "heatmap-cellule-selectionnee")
            assertTrue(scene.sendKeyEvent(KeyEvent(Key.DirectionRight, KeyEventType.KeyDown)))
            val next = render(scene, "heatmap-cellule-suivante")
            assertNotEquals(selected.getRGB(200, 220), next.getRGB(200, 220))
            for (choice in HeatmapPalette.entries) {
                assertTrue(choice.stops.zipWithNext().all { (lighter, darker) -> lighter.luminance() > darker.luminance() })
            }
            assertContentEquals(bytes, Files.readAllBytes(archive.path))
        } finally { scene.close() }

        val stats = ImageComposeScene(460, 1060, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme {
                Panel {
                    GlobalGroupingDetails(group.grouping, GroupingUnit.CENTIMETERS)
                    DirectionalDetails(spatial)
                }
            }
        }
        try {
            val image = render(stats, "heatmap-statistiques-globales")
            assertTrue((16..440).any { x -> (65..340).any { y -> image.getRGB(x, y) == 0xff132b2e.toInt() } })
        } finally { stats.close() }
    }

    @Test fun `zone histogram renders both archive bars on one scale at minimum width`(
        @TempDir temporary: Path,
    ): Unit = runBlocking {
        val archive = recipeArchive()
        val codec = ArchiveV4JsonCodec()
        fun open(name: String, bytes: ByteArray) = assertIs<OpenArchiveResult.Opened>(
            ArchiveReader().open(Files.write(temporary.resolve(name), bytes))).archive
        val a = open("a-zones.json", codec.encode(archive))
        val b = open("b-zones.json", codec.encode(crossArchive(archive)))
        val catalog = ExplorerCatalog(a, b)
        val mixed = catalog.sessions.single { it.entry.header.title.contains("mixte") }
        val reference = catalog.sessions.single { it.entry.header.title.contains("comparaison") }
        val other = catalog.sessions.single { it.entry.header.title.contains("autre contenu") }
        val picks = mapOf(
            mixed to ExplorerEndSelection.Individual(setOf(mixed.ends.first().end.uuid)),
            reference to ExplorerEndSelection.Individual(reference.ends.take(2).map { it.end.uuid }.toSet()),
            other to ExplorerEndSelection.WholeSession,
        )
        val series = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(), picks, INCLUDE_MISSES)).series.single()
        val scene = ImageComposeScene(478, 520, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    explorerZoneItems(series)
                }
            }
        }
        try {
            val image = render(scene, "zones-comparaison-minimum")
            fun span(color: Int) = (0 until image.height).maxOf { y ->
                (0 until image.width).count { x -> image.getRGB(x, y) == color }
            }
            val aSpan = span(0xff17604e.toInt())
            val bSpan = span(0xff285e96.toInt())
            assertTrue(bSpan > 40 && kotlin.math.abs(aSpan - 2 * bSpan) < 10, "barres A=$aSpan B=$bSpan")
        } finally { scene.close() }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun `result tabs select each section directly at minimum width`(@TempDir temporary: Path): Unit = runBlocking {
        val (archive, catalog, applied) = combinedExploration(temporary)
        val state = ExplorerViewState().apply {
            this.catalog = catalog
            this.applied = applied
            showingResults = true
        }
        val roots = mutableSetOf<PlatformRootForTest>()
        val context = object : ComposeSceneContext {
            override val platformContext = object : PlatformContext by PlatformContext.Empty {
                override val rootForTestListener = object : PlatformContext.RootForTestListener {
                    override fun onRootForTestCreated(root: PlatformRootForTest) { roots.add(root) }
                    override fun onRootForTestDisposed(root: PlatformRootForTest) { roots.remove(root) }
                }
            }
        }
        val size = IntSize(510, 490)
        val scene = CanvasLayersComposeScene(density = Density(1f), size = size,
            coroutineContext = coroutineContext, composeSceneContext = context)
        fun tab(page: ExplorerResultPage) = roots.flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }.single { node ->
            node.config.getOrNull(SemanticsProperties.Role) == Role.Tab &&
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == page.label } == true
        }
        try {
            scene.setContent { DesktopTheme { ExplorerScreen(archive, null, state) { _, _ -> } } }
            Surface.makeRasterN32Premul(size.width, size.height).use { surface ->
                fun recompose() {
                    frameNanos += 200_000_000L
                    scene.render(surface.canvas.asComposeCanvas(), frameNanos)
                }
                recompose()
                for (page in listOf(ExplorerResultPage.ZONES, ExplorerResultPage.HEATMAP,
                    ExplorerResultPage.STATISTICS, ExplorerResultPage.ENDS)) {
                    val target = tab(page)
                    assertTrue(target.boundsInRoot.width > 0f && target.boundsInRoot.height > 0f)
                    assertTrue(target.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true)
                    recompose()
                    assertEquals(page, state.resultPage)
                    assertEquals(true, tab(page).config.getOrNull(SemanticsProperties.Selected))
                    assertSame(applied, state.applied)
                }
            }
        } finally { scene.close() }
    }

    @Test fun `heatmaps restore distinct cells after resizing and isolate grids and series`(
        @TempDir temporary: Path,
    ): Unit = runBlocking {
        val (_, _, applied) = combinedExploration(temporary)
        val shared = applied.result.series.first { it.archives.size == 2 }
        val other = applied.result.series.first { it.scope.configuration != shared.scope.configuration }
        val grids = mapOf(16 to applied.spatialByResolution.getValue(16), 8 to applied.result.spatialGrids(8))
        val fields = grids.mapValues { (_, groups) ->
            groups.mapValues { (_, distributions) -> distributions.mapValues { HeatmapField(it.value, HeatmapMetric.COUNT) } }
        }
        val cells = applied.heatmapCells
        val a = HeatmapSelectionKey(shared.scope, ArchiveSlot.A, 16)
        val b = a.copy(slot = ArchiveSlot.B)
        var width by mutableStateOf(760.dp)
        var resolution by mutableStateOf(16)
        var series by mutableStateOf(shared)
        var analysis by mutableStateOf(applied)
        val scene = ImageComposeScene(780, 970, Density(1f), coroutineContext = coroutineContext) {
            DesktopTheme {
                Box(Modifier.width(width)) {
                    val current = fields.getValue(resolution).getValue(series.scope)
                    HeatmapComparison(analysis, series, current, HeatmapMode.CELLS,
                        current.values.maxOf { it.maximum }, HeatmapPalette.BLUE, 1.2f)
                }
            }
        }
        fun changedRows(image: java.awt.image.BufferedImage, reference: java.awt.image.BufferedImage, rows: IntRange) =
            rows.any { y -> (0 until image.width).any { x -> image.getRGB(x, y) != reference.getRGB(x, y) } }
        try {
            frame(scene).close()
            tap(scene, 182f, 235f)
            tap(scene, 592f, 266f)
            val selected = cells.toMap()
            assertEquals(setOf(a, b), selected.keys)
            assertNotEquals(selected[a], selected[b])

            width = 480.dp
            val stacked = render(scene, "heatmaps-cellules-empilees")
            cells.clear()
            val stackedWithoutSelection = render(scene, "heatmaps-empilees-sans-cellule")
            assertTrue(changedRows(stacked, stackedWithoutSelection, 100..390), "cellule de A")
            assertTrue(changedRows(stacked, stackedWithoutSelection, 520..850), "cellule de B")
            cells.putAll(selected)
            width = 760.dp
            val sideBySide = render(scene, "heatmaps-cellules-cote-a-cote")
            assertEquals(selected, cells.toMap())

            resolution = 8
            val grid8 = render(scene, "heatmaps-autre-resolution")
            cells.clear()
            assertFalse(changedRows(grid8, render(scene, "heatmaps-autre-resolution-sans-cellule"), 90..390))
            cells.putAll(selected)
            resolution = 16
            series = other
            val otherSeries = render(scene, "heatmap-autre-configuration")
            cells.clear()
            assertFalse(changedRows(otherSeries, render(scene, "heatmap-autre-configuration-sans-cellule"), 90..390))
            cells.putAll(selected)
            series = shared
            analysis = AppliedExploration(applied.query, applied.result, grids.getValue(16))
            val newResult = render(scene, "heatmaps-nouvelle-analyse")
            assertTrue(changedRows(sideBySide, newResult, 100..390))
        } finally { scene.close() }
    }

    @Test fun calibratedCanvasMapsPointerToOrientedOriginalAndUsesExactProfile(): Unit = runBlocking {
        val raster = java.awt.image.BufferedImage(160, 100, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val layer = PhotoLayer(previewBitmap(raster), PhotoPoint(0.0,0.0), 1)
        val target = ClassicTargetFixtures.classic40.copy(isBuiltIn = false, xRingEnabled = false,
            innerTenRadiusNormalized = 0f, zones = listOf(TargetZone(10,0f,.6f,"inner","#ffffff"),
                TargetZone(1,.6f,1f,"outer","#555555")))
        val draft = CalibrationDraft(marks = mapOf(Landmark.CENTER to PhotoPoint(80.0,50.0),
            Landmark.RIGHT to PhotoPoint(120.0,50.0)))
        val alignment = assessCalibration(draft,PixelSize(160,100))
        var overlay by mutableStateOf(false)
        var rectified by mutableStateOf(false)
        var point: PhotoPoint? = null
        val view = PhotoViewport(PixelSize(160,100),PixelSize(320,320),PhotoPoint(80.0,50.0),2.0,1)
        val scene = ImageComposeScene(320,320,Density(1f),coroutineContext = coroutineContext) {
            if (rectified) RectifiedCanvas(layer.bitmap,target,overlay)
            else CalibrationCanvas(view,layer,null,target,alignment,draft,Landmark.CENTER,overlay,
                { point = it }, { _,_ -> }, {})
        }
        try {
            frame(scene).close()
            tap(scene, 200f, 240f)
            assertEquals(PhotoPoint(100.0,40.0), point)
            rectified = true
            val plain = render(scene, "calibration-redressee")
            overlay = true
            val rings = render(scene, "calibration-profil-personnalise")
            // A .6 radius occupies 96 px in this square. No other inner rings belong to this profile.
            assertTrue((254..258).any { rings.getRGB(it,160) != plain.getRGB(it,160) })
            assertEquals(plain.getRGB(224,160), rings.getRGB(224,160))
        } finally { scene.close() }
    }

    @Test fun photoMarksAndArchivedPointsHaveDistinctPositionsInBothViews(): Unit = runBlocking {
        val size = PixelSize(160,160)
        val layer = PhotoLayer(previewBitmap(java.awt.image.BufferedImage(160,160,
            java.awt.image.BufferedImage.TYPE_INT_RGB)), PhotoPoint(0.0,0.0), 1)
        val draft = CalibrationDraft(marks = mapOf(Landmark.CENTER to PhotoPoint(80.0,80.0),
            Landmark.RIGHT to PhotoPoint(120.0,80.0), Landmark.TOP to PhotoPoint(80.0,40.0),
            Landmark.LEFT to PhotoPoint(40.0,80.0)))
        val fit = assessCalibration(draft,size)
        val mark = PhotoAnnotation(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), PhotoOrientation.NORMAL,
            PhotoPoint(60.0,80.0), "", null)
        val decoration = PhotoOverlay(listOf(mark), null, listOf(PhotoPoint(.5,0.0)))
        val view = PhotoViewport(size, size, PhotoPoint(80.0,80.0),1.0,0)
        var rectified by mutableStateOf(false)
        val target = ClassicTargetFixtures.classic40
        val scene = ImageComposeScene(160,160,Density(1f),coroutineContext = coroutineContext) {
            if (rectified) RectifiedCanvas(layer.bitmap,target,false,decoration,fit,size)
            else CalibrationCanvas(view,layer,null,target,fit,draft,Landmark.CENTER,false,{}, { _,_ -> }, {}, decoration)
        }
        fun assertInk(img: java.awt.image.BufferedImage, x: Int, rgb: Int) {
            assertTrue((x-8..x+8).any { u -> (72..88).any { v -> (img.getRGB(u,v) and 0xffffff) == rgb } })
        }
        try {
            val original = render(scene, "reperes-originaux")
            assertInk(original,60,0xffab46)
            assertInk(original,100,0x77ff7f)
            rectified = true
            val square = render(scene, "reperes-redresses")
            assertInk(square,40,0xffab46)
            assertInk(square,120,0x77ff7f)
        } finally { scene.close() }
    }

    @Test fun rectifiedViewReusesOnlyTheCurrentPhotoAndFit(@TempDir directory: Path): Unit = runBlocking {
        fun solid(color: Int) = java.awt.image.BufferedImage(120,120,java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
            setRGB(0,0,120,120,IntArray(120*120) { color },0,120)
        }
        val store = PhotoStorage(directory.resolve("private"))
        val key = PhotoEnd("a".repeat(64), 42, 4, java.util.UUID.randomUUID(), java.util.UUID.randomUUID())
        fun source(name: String, color: Int): CalibrationSource {
            val path = directory.resolve(name)
            ImageIO.write(solid(color),"png",path.toFile())
            val photo = store.attach(key.copy(end = java.util.UUID.randomUUID()),path).association!!
            return store.calibrationSource(photo,PhotoOrientation.NORMAL,path)!!
        }
        val green = 0xff21a532.toInt()
        val blue = 0xff18339c.toInt()
        val red = 0xffba2325.toInt()
        val first = source("one.png",green)
        val second = source("two.png",blue)
        var current by mutableStateOf(first)
        var rectified by mutableStateOf(true)
        var error: String? = null
        val size = PixelSize(120,120)
        val base = PhotoLayer(previewBitmap(solid(red)),PhotoPoint(0.0,0.0),1)
        var draft by mutableStateOf(CalibrationDraft(marks = mapOf(Landmark.CENTER to PhotoPoint(60.0,60.0),
            Landmark.RIGHT to PhotoPoint(90.0,60.0))))
        val scene = ImageComposeScene(360,260,Density(1f),coroutineContext = coroutineContext) {
            val fit = androidx.compose.runtime.remember(draft) { assessCalibration(draft,size) }
            DesktopTheme { CalibrationViews(Modifier.fillMaxSize(),current,base,size,ClassicTargetFixtures.classic40,
                draft,fit,Landmark.CENTER,rectified,false,{}, { error = it }, {}) }
        }
        suspend fun awaitColor(color: Int) = withTimeout(10_000L) {
            while (true) {
                val bytes = frame(scene).use { it.encodeToData()!!.use { data -> data.bytes } }
                if (ImageIO.read(ByteArrayInputStream(bytes)).getRGB(155,80) == color) break
                delay(15)
            }
        }
        try {
            awaitColor(green)
            rectified = false
            awaitColor(red)
            first.close()
            rectified = true
            awaitColor(green)
            delay(200)
            assertNull(error)
            current = second
            awaitColor(blue)
            second.close()
            draft = draft.copy(marks = draft.marks + (Landmark.RIGHT to PhotoPoint(94.0,60.0)))
            withTimeout(10_000L) {
                while (error == null) { frame(scene).close(); delay(15) }
            }
            awaitColor(0xff24282b.toInt())
        } finally { scene.close(); first.close(); second.close() }
    }

    private fun combinedExploration(directory: Path): Triple<OpenedArchive, ExplorerCatalog, AppliedExploration> {
        val recipe = recipeArchive()
        val codec = ArchiveV4JsonCodec()
        fun open(name: String, bytes: ByteArray) = assertIs<OpenArchiveResult.Opened>(
            ArchiveReader().open(Files.write(directory.resolve(name), bytes))).archive
        val a = open("a.json", codec.encode(recipe))
        val b = open("b.json", codec.encode(crossArchive(recipe)))
        val catalog = ExplorerCatalog(a, b)
        val picks = catalog.sessions.filter {
            it.entry.header.title.contains("mixte") || it.entry.header.title.contains("autre contenu")
        }.associateWith { ExplorerEndSelection.WholeSession }
        val query = ExplorerQuery(ExplorerFilters(), picks, INCLUDE_MISSES)
        val result = exploreStatistics(catalog, query)
        return Triple(a, catalog, AppliedExploration(query, result, result.spatialGrids(DEFAULT_HEATMAP_RESOLUTION)))
    }

    private var frameNanos = 0L

    private fun frame(scene: ImageComposeScene): org.jetbrains.skia.Image {
        frameNanos += 200_000_000L
        return scene.render(frameNanos)
    }

    private suspend fun tap(scene: ImageComposeScene, x: Float, y: Float) {
        scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
        scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
        yield()
        frame(scene).close()
        yield()
    }

    private fun render(scene: ImageComposeScene, name: String): java.awt.image.BufferedImage {
        frame(scene).close()
        val bytes = frame(scene).use { image -> image.encodeToData()!!.use { it.bytes } }
        val path = Path.of("build/reports/visual/$name.png")
        Files.createDirectories(path.parent)
        Files.write(path, bytes)
        return checkNotNull(ImageIO.read(ByteArrayInputStream(bytes)))
    }
}
