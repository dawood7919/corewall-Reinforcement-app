package com.corewall.qaqc.sdbars

import com.corewall.qaqc.sdbars.engine.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.math.PI

/**
 * محرّك SD Bars على الـJVM: الهندسة، طول القص، الأوزان، الـBBS، التحويلات،
 * الالتقاط، التراجع، الحفظ، والتصدير. أي "تحسين" بيغيّر رقم بيوقع هنا.
 */
class SdEngineTest {

    private val std = SdStandard.BS8666
    private fun bar(shape: BarShape, d: Int = 12, q: Int = 1) =
        SdShapes.create(shape, "B01", d, q, Pt(0.0, 0.0))

    // ───────────────────────────── طول القص

    @Test fun deduction90MatchesCentrelineFormula() {
        val r = 24.0; val d = 12.0
        val expected = 2 * (r + d) - PI / 2 * (r + d / 2)
        assertEquals(expected, SdCutting.deduction(90.0, r, d)!!, 1e-9)
        // قريب من تقريب BS 8666 للشكل 11 (0.5r + d = 24).
        assertEquals(24.0, SdCutting.deduction(90.0, r, d)!!, 1.0)
    }

    @Test fun deduction180UsesOutsideDimension() {
        val r = 24.0; val d = 12.0
        assertEquals((r + d) - PI * (r + d / 2), SdCutting.deduction(180.0, r, d)!!, 1e-9)
        assertNull(SdCutting.deduction(0.0, r, d))
        assertNull(SdCutting.deduction(190.0, r, d))
    }

    @Test fun standardRadiusFollowsBs8666Table() {
        assertEquals(24.0, std.radiusFor(12), 1e-9)
        assertEquals(32.0, std.radiusFor(16), 1e-9)
        assertEquals(70.0, std.radiusFor(20), 1e-9)
        assertEquals(112.0, std.radiusFor(32), 1e-9)
    }

    @Test fun straightBarIsItsLength() {
        val b = SdShapes.setLeg(bar(BarShape.STRAIGHT, 16), 0, 3000.0)
        val c = SdCutting.compute(b, std)
        assertEquals(CutStatus.OK, c.status)
        assertEquals(3000.0, c.value!!, 1e-9)
    }

    @Test fun lBarSubtractsOneBendAndRoundsUpTo25() {
        var b = bar(BarShape.L_SHAPE, 12)
        b = SdShapes.setLeg(b, 0, 1200.0)
        b = SdShapes.setLeg(b, 1, 600.0)
        val c = SdCutting.compute(b, std)
        val raw = 1800 - SdCutting.deduction(90.0, 24.0, 12.0)!!
        assertEquals(raw, c.calculated!!, 1e-9)
        assertEquals(1800.0, c.value!!, 1e-9) // 1775.1 ← لأقرب 25 لفوق
        assertTrue(c.steps.any { it.label.startsWith("Bend 90") })
    }

    @Test fun simpleSumWarns() {
        val b = SdShapes.setLeg(SdShapes.setLeg(bar(BarShape.L_SHAPE), 0, 1000.0), 1, 500.0)
        val c = SdCutting.compute(b, std.copy(method = CuttingMethod.SIMPLE_SUM, roundUpTo = 1))
        assertEquals(1500.0, c.value!!, 1e-9)
        assertTrue(c.warnings.any { it.contains("Simple sum") })
    }

    @Test fun missingHookLengthIsIncompleteNotGuessed() {
        val c = SdCutting.compute(bar(BarShape.RECT_STIRRUP, 10), std)
        assertEquals(CutStatus.INCOMPLETE, c.status)
        assertNull(c.value)
        assertTrue(c.missing.contains("Start hook length"))
        assertTrue(c.missing.contains("End hook length"))
    }

    @Test fun stirrupWithHooksDeductsAllBends() {
        val b = bar(BarShape.RECT_STIRRUP, 10).copy(
            startHook = Hook(135.0, 100.0), endHook = Hook(135.0, 100.0)
        )
        val c = SdCutting.compute(b, std.copy(roundUpTo = 1))
        val r = 20.0; val d = 10.0
        val expected = (300 + 600 + 300 + 600 + 200) -
            3 * SdCutting.deduction(90.0, r, d)!! - 2 * SdCutting.deduction(135.0, r, d)!!
        assertEquals(expected, c.calculated!!, 1e-9)
        assertEquals(CutStatus.OK, c.status)
    }

    @Test fun circularUsesCentrelineCircumferencePlusLap() {
        val b = bar(BarShape.CIRCULAR, 12).copy(circleDiameter = 1000.0, lap = 500.0)
        val c = SdCutting.compute(b, std)
        assertEquals(PI * 988 + 500, c.calculated!!, 1e-9)
        assertEquals(3625.0, c.value!!, 1e-9)
        val missing = SdCutting.compute(bar(BarShape.CIRCULAR, 12), std)
        assertEquals(CutStatus.INCOMPLETE, missing.status)
        assertTrue(missing.missing.contains("Lap length"))
    }

    @Test fun overrideIsUsedWithWarning() {
        val b = bar(BarShape.STRAIGHT).copy(cuttingOverride = 2950.0)
        val c = SdCutting.compute(b, std)
        assertEquals(CutStatus.OVERRIDDEN, c.status)
        assertEquals(2950.0, c.value!!, 1e-9)
        assertTrue(c.warnings.any { it.startsWith("Manual cutting length") })
    }

    @Test fun shortLegWarns() {
        var b = bar(BarShape.U_SHAPE, 25)
        b = SdShapes.setLeg(b, 1, 100.0) // ثنيتين بـ r=87.5 مايدخلوش في 100
        val c = SdCutting.compute(b, std)
        assertTrue(c.warnings.any { it.startsWith("B = 100") })
    }

    @Test fun unitWeightIsDSquaredOver162() {
        assertEquals(144 / 162.0, SdWeight.unitWeight(12), 1e-12)
        assertEquals(1024 / 162.0, SdWeight.unitWeight(32), 1e-12)
    }

    // ───────────────────────────── الهندسة والأشكال

    @Test fun lShapeGeometryHasRealDimensions() {
        val p = SdBarGeometry.path(bar(BarShape.L_SHAPE))
        assertEquals(3, p.points.size)
        assertEquals(0.0, p.points[1].x, 1e-6); assertEquals(-1200.0, p.points[1].y, 1e-6)
        assertEquals(600.0, p.points[2].x, 1e-6); assertEquals(-1200.0, p.points[2].y, 1e-6)
        assertEquals(listOf(1200.0, 600.0), p.segs.map { it.value })
    }

    @Test fun changingADimensionChangesTheGeometry() {
        val b = SdShapes.setLeg(bar(BarShape.STRAIGHT), 0, 2500.0)
        assertEquals(2500.0, SdBarGeometry.path(b).points.last().x, 1e-9)
        val b2 = SdShapes.setLeg(b, 0, 3000.0)
        assertEquals(3000.0, SdBarGeometry.path(b2).points.last().x, 1e-9)
    }

    @Test fun stirrupLoopClosesOnItself() {
        val b = bar(BarShape.RECT_STIRRUP).copy(startHook = null, endHook = null)
        val p = SdBarGeometry.path(b)
        assertEquals(0.0, p.points.first().dist(p.points.last()), 1e-6)
    }

    @Test fun stirrupLegsStayPaired() {
        val b = SdShapes.setLeg(bar(BarShape.RECT_STIRRUP), 0, 350.0)
        assertEquals(350.0, b.legs[0].length, 0.0)
        assertEquals(350.0, b.legs[2].length, 0.0)
        assertEquals(600.0, b.legs[1].length, 0.0)
        val sq = SdShapes.setLeg(bar(BarShape.SQUARE_STIRRUP), 1, 250.0)
        assertTrue(sq.legs.all { it.length == 250.0 })
    }

    @Test fun changeShapeKeepsDimensionsAndIdentity() {
        val b = SdShapes.setLeg(bar(BarShape.L_SHAPE, 16, 7), 0, 1500.0).copy(notes = "n")
        val u = SdShapes.changeShape(b, BarShape.U_SHAPE)
        assertEquals(BarShape.U_SHAPE, u.shape)
        assertEquals(1500.0, u.legs[0].length, 0.0)
        assertEquals(16, u.diameter); assertEquals(7, u.quantity); assertEquals("n", u.notes)
        assertEquals(2, u.bends.size)
    }

    @Test fun everyLibraryShapeHasConsistentData() {
        BarShape.values().forEach { s ->
            val b = bar(s)
            if (s != BarShape.CIRCULAR) assertEquals(s.name, b.legs.size - 1, b.bends.size)
            assertTrue(s.name, SdBarGeometry.path(b).points.size >= 2)
        }
    }

    @Test fun manualPolylineBecomesBar() {
        val b = SdShapes.fromPolyline(
            listOf(Pt(100.0, 100.0), Pt(1100.0, 100.0), Pt(1100.0, 600.0)), "B05", 16, 4
        )!!
        assertEquals(listOf(1000.0, 500.0), b.legs.map { it.length })
        assertEquals(listOf(90.0), b.bends)
        val p = SdBarGeometry.path(b)
        assertEquals(1100.0, p.points.last().x, 1e-6)
        assertEquals(600.0, p.points.last().y, 1e-6)
    }

    @Test fun arcThroughThreePoints() {
        val a = SdTransform.arcFrom3(Pt(1000.0, 0.0), Pt(0.0, 1000.0), Pt(-1000.0, 0.0), "a")!!
        assertEquals(0.0, a.c.dist(Pt(0.0, 0.0)), 1e-6)
        assertEquals(1000.0, a.r, 1e-6)
        assertEquals(180.0, a.sweepDeg, 1e-6)
        val bar = SdShapes.fromArc(a, "B1", 12, 1)
        assertEquals(PI * 1000, bar.legs[0].developed(), 1e-6)
        val end = SdBarGeometry.path(bar).points.last()
        assertEquals(0.0, end.dist(Pt(-1000.0, 0.0)), 1.0)
    }

    // ───────────────────────────── BBS

    private fun docOf(vararg bars: SdBar) =
        SdDocument(bars.mapIndexed { i, b -> SdBarEntity("e$i", b) })

    @Test fun bbsTotalsAndDiameterDistribution() {
        val s = SdShapes.setLeg(bar(BarShape.STRAIGHT, 16, 10), 0, 3000.0).copy(mark = "B01")
        var l = bar(BarShape.L_SHAPE, 12, 5).copy(mark = "B02")
        l = SdShapes.setLeg(SdShapes.setLeg(l, 0, 1200.0), 1, 600.0)
        val rows = SdBbs.rows(docOf(s, l))
        val sum = SdBbs.summary(rows)
        assertEquals(15, sum.totalQuantity)
        assertEquals(30.0 + 9.0, sum.totalLengthM, 1e-9)
        val w = 30.0 * 256 / 162 + 9.0 * 144 / 162
        assertEquals(w, sum.totalWeight, 1e-9)
        assertEquals(30.0 * 256 / 162, sum.weightByDiameter[16]!!, 1e-9)
        assertEquals(0, sum.incomplete)
    }

    @Test fun bbsFollowsTheDrawing() {
        val d0 = docOf(SdShapes.setLeg(bar(BarShape.STRAIGHT, 16, 2), 0, 2000.0))
        assertEquals(2000.0, SdBbs.rows(d0)[0].cuttingLength!!, 0.0)
        val e = d0.bars[0]
        val d1 = d0.replace(e.copy(bar = SdShapes.setLeg(e.bar, 0, 2500.0).copy(diameter = 20, quantity = 3)))
        val r = SdBbs.rows(d1)[0]
        assertEquals(2500.0, r.cuttingLength!!, 0.0)
        assertEquals(20, r.diameter); assertEquals(3, r.quantity)
        assertEquals(0, SdBbs.rows(d1.remove(setOf(e.id))).size)
    }

    @Test fun incompleteRowsAreExcludedFromTotals() {
        val rows = SdBbs.rows(docOf(bar(BarShape.RECT_STIRRUP, 10, 20), bar(BarShape.STRAIGHT, 12, 1)))
        val s = SdBbs.summary(rows)
        assertEquals(1, s.incomplete)
        assertEquals(3.0, s.totalLengthM, 1e-9)
    }

    @Test fun groupingSortingFilteringSearching() {
        val a = bar(BarShape.STRAIGHT, 12, 2).copy(mark = "B10")
        val b = bar(BarShape.STRAIGHT, 12, 3).copy(mark = "B10")
        val c = bar(BarShape.STRAIGHT, 16, 1).copy(mark = "B2")
        val rows = SdBbs.rows(docOf(a, b, c))
        val g = SdBbs.apply(rows, BbsQuery(groupSimilar = true))
        assertEquals(2, g.size)
        assertEquals(5, g.first { it.mark == "B10" }.quantity)
        assertEquals(listOf("e0", "e1"), g.first { it.mark == "B10" }.entityIds)
        // نفس العلامة = صف واحد دايماً (زي Position في ASD).
        assertEquals(2, rows.size)
        assertEquals(listOf("B2", "B10"), SdBbs.apply(rows, BbsQuery(sort = BbsSort.MARK)).map { it.mark })
        assertEquals(1, SdBbs.apply(rows, BbsQuery(diameter = 16)).size)
        assertEquals(1, SdBbs.apply(rows, BbsQuery(search = "b10")).size)
    }

    // ───────────────────────────── التحويلات والالتقاط والاختيار

    @Test fun viewportRoundTripAndZoomAnchor() {
        val vp = SdViewport(0.5, 100.0, 400.0)
        val w = Pt(1234.0, -567.0)
        val s = vp.toScreen(w)
        assertEquals(0.0, vp.toWorld(s).dist(w), 1e-9)
        val z = vp.zoomAt(2.0, 300.0, 200.0)
        val before = vp.toWorld(300.0, 200.0)
        val after = z.toWorld(300.0, 200.0)
        assertEquals(0.0, before.dist(after), 1e-9)
        assertEquals(1.0, z.scale, 1e-12)
    }

    @Test fun fitShowsWholeDrawing() {
        val b = Bounds(-500.0, -200.0, 4500.0, 1800.0)
        val vp = SdViewport.fit(b, 1000.0, 600.0)
        listOf(Pt(b.minX, b.minY), Pt(b.maxX, b.maxY)).forEach {
            val s = vp.toScreen(it)
            assertTrue(s.x in 0.0..1000.0 && s.y in 0.0..600.0)
        }
    }

    @Test fun gridStepIsRoundAndReadable() {
        assertEquals(100.0, SdViewport.gridStep(0.24), 1e-9)
        assertEquals(50.0, SdViewport.gridStep(0.5), 1e-9)
        assertEquals(1000.0, SdViewport.gridStep(0.024), 1e-9)
    }

    @Test fun objectSnapBeatsGrid() {
        val doc = SdDocument(listOf(SdLine("l", Pt(0.0, 0.0), Pt(1000.0, 0.0))))
        val vp = SdViewport(1.0)
        val s = SdSnap.snap(Pt(1007.0, 6.0), doc, vp, true, true, 100.0)
        assertEquals(SnapKind.END, s.kind)
        assertEquals(1000.0, s.point.x, 0.0)
        val g = SdSnap.snap(Pt(437.0, 260.0), doc, vp, true, true, 100.0)
        assertEquals(SnapKind.GRID, g.kind)
        assertEquals(Pt(400.0, 300.0), g.point)
        val none = SdSnap.snap(Pt(437.0, 260.0), doc, vp, false, false, 100.0)
        assertEquals(Pt(437.0, 260.0), none.point)
    }

    @Test fun angleSnapStraightensAlmostHorizontalLines() {
        val s = SdSnap.snapAngle(Pt(0.0, 0.0), Pt(1000.0, 30.0))
        assertEquals(SnapKind.ANGLE, s.kind)
        assertEquals(0.0, s.point.y, 1e-6)
    }

    @Test fun pickReturnsTopmost() {
        val doc = SdDocument(listOf(
            SdLine("under", Pt(0.0, 0.0), Pt(1000.0, 0.0)),
            SdLine("over", Pt(0.0, 0.0), Pt(1000.0, 0.0))
        ))
        assertEquals("over", SdHit.pick(Pt(500.0, 5.0), doc, 10.0)!!.id)
        assertNull(SdHit.pick(Pt(500.0, 50.0), doc, 10.0))
    }

    @Test fun editingLinkedDimensionResizesTheLine() {
        val line = SdLine("l", Pt(0.0, 0.0), Pt(1000.0, 0.0))
        val dim = SdDimension("d", line.a, line.b, targetId = "l")
        val out = SdTransform.setDimensionValue(SdDocument(listOf(line, dim)), dim, 1250.0)
        assertEquals(1250.0, (out.byId("l") as SdLine).b.x, 1e-9)
        assertEquals(1250.0, (out.byId("d") as SdDimension).value, 1e-9)
    }

    @Test fun simplifyKeepsCorners() {
        val pts = (0..100).map { Pt(it * 10.0, 0.3 * (it % 2)) } + (1..50).map { Pt(1000.0, it * 10.0) }
        val s = SdTransform.simplify(pts, 5.0)
        assertEquals(3, s.size)
        assertEquals(0.0, s[1].dist(Pt(1000.0, 0.0)), 1.0)
    }

    // ───────────────────────────── التراجع والحفظ

    @Test fun undoRedo() {
        val h = SdHistory()
        val d0 = SdDocument()
        val d1 = d0.add(SdLine("a", Pt(0.0, 0.0), Pt(1.0, 1.0)))
        val d2 = d1.add(SdLine("b", Pt(0.0, 0.0), Pt(2.0, 2.0)))
        h.record(d0); h.record(d1)
        assertEquals(d1, h.undo(d2))
        assertEquals(d0, h.undo(d1))
        assertNull(h.undo(d0))
        assertEquals(d1, h.redo(d0))
        h.record(d1) // أمر جديد بيمسح الإعادة
        assertFalse(h.canRedo)
    }

    @Test fun documentRoundTripsThroughJson() {
        val doc = SdDocument(
            listOf(
                SdLine("1", Pt(0.0, 0.0), Pt(1.0, 2.0)),
                SdPolyline("2", listOf(Pt(0.0, 0.0), Pt(5.0, 5.0)), closed = true),
                SdRect("3", Pt(0.0, 0.0), Pt(3.0, 3.0)),
                SdCircle("4", Pt(1.0, 1.0), 5.0),
                SdArc("5", Pt(0.0, 0.0), 10.0, 0.0, 90.0),
                SdFreehand("6", listOf(Pt(0.0, 0.0), Pt(1.0, 1.0))),
                SdText("7", Pt(0.0, 0.0), "COVER 50", 80.0),
                SdArrow("8", Pt(0.0, 0.0), Pt(1.0, 0.0)),
                SdDimension("9", Pt(0.0, 0.0), Pt(100.0, 0.0), 50.0, 3.0, "1", null),
                SdBarEntity("10", bar(BarShape.RECT_STIRRUP).copy(startHook = Hook(135.0, 100.0)))
            ),
            std.copy(roundUpTo = 10)
        )
        assertEquals(doc, SdJson.decode(SdJson.encode(doc)))
        assertNull(SdJson.decode("{not json"))
        assertEquals(SdDocument(), SdJson.decode(""))
    }

    @Test fun nextMarkSkipsUsed() {
        val d = docOf(bar(BarShape.STRAIGHT).copy(mark = "B01"), bar(BarShape.STRAIGHT).copy(mark = "B02"))
        assertEquals("B03", d.nextMark())
    }

    // ───────────────────────────── التصدير

    @Test fun xlsxHasFormulasAndValues() {
        val s = SdShapes.setLeg(bar(BarShape.STRAIGHT, 16, 10), 0, 3000.0)
        val rows = SdBbs.rows(docOf(s))
        val out = ByteArrayOutputStream()
        SdXlsx.write(rows, SdXlsx.Meta(project = "BHR & <T1>"), out)
        val files = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                files[e.name] = z.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(files.keys.containsAll(listOf(
            "[Content_Types].xml", "xl/workbook.xml", "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml", "xl/styles.xml"
        )))
        val sheet = files["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("<f>G6*F6/1000</f><v>30</v>"))
        assertTrue(sheet.contains("<f>D6*D6/162</f>"))
        assertTrue(sheet.contains("BHR &amp; &lt;T1&gt;"))
        assertTrue(files["xl/worksheets/sheet2.xml"]!!.contains("SUMIF("))
        assertEquals("AA", SdXlsx.colName(26))
    }

    @Test fun sheetLayoutStaysInsideTheBorder() {
        for (paper in Paper.values()) for (land in listOf(true, false)) for (bbs in listOf(true, false)) {
            val f = SdSheetLayout.frame(SheetSpec(paper, land, null, bbs))
            listOfNotNull(f.drawing, f.bbs, f.notes, f.title).forEach {
                assertTrue("$paper $land $it", it.x >= f.border.x - 1e-9 && it.right <= f.border.right + 1e-9)
                assertTrue("$paper $land $it", it.y >= f.border.y - 1e-9 && it.bottom <= f.border.bottom + 1e-9)
                assertTrue(it.w > 0 && it.h > 0)
            }
        }
    }

    @Test fun scaleChoiceAndPagination() {
        val area = Box(0.0, 0.0, 200.0, 150.0)
        val world = Bounds(0.0, 0.0, 3000.0, 1200.0)
        assertEquals(20, SdSheetLayout.chooseScale(world, area, null).denominator)
        val asked = SdSheetLayout.chooseScale(world, area, 10)
        assertFalse(asked.fits); assertEquals(20, asked.denominator)
        assertTrue(SdSheetLayout.chooseScale(world, area, 50).fits)
        assertEquals(listOf(0 until 10, 10 until 30, 30 until 35), SdSheetLayout.paginate(35, 10, 20))
        assertEquals(listOf(IntRange.EMPTY, 0 until 5), SdSheetLayout.paginate(5, 0, 20))
    }

    @Test fun labelsDoNotOverlap() {
        val boxes = listOf(LabelBox(100.0, 100.0, 60.0, 20.0), LabelBox(110.0, 105.0, 60.0, 20.0))
        val placed = SdLabels.place(boxes, listOf(Pt(0.0, -1.0), Pt(0.0, -1.0)), 12.0)
        assertFalse(placed[0].overlaps(placed[1]))
    }

    // ─────────────── رسم السيخ الحقيقي (لفّات الثني)

    private fun polyLen(p: List<Pt>) = p.zipWithNext { a, b -> a.dist(b) }.sum()

    @Test fun filletRoundsCornerWithCentrelineRadius() {
        val pts = listOf(Pt(0.0, 0.0), Pt(1000.0, 0.0), Pt(1000.0, 600.0))
        val rc = 30.0
        val f = SdBarGeometry.filleted(pts, rc, arcStepDeg = 1.0)
        assertEquals(pts.first(), f.first())
        assertEquals(pts.last(), f.last())
        // ركن 90°: الطول بيقل بـ 2rc − (π/2)rc.
        val expected = 1600.0 - (2 * rc - PI / 2 * rc)
        assertEquals(expected, polyLen(f), 0.5)
        // مفيش نقطة بتعدّي الركن الحاد.
        assertTrue(f.all { it.x <= 1000.0 + 1e-6 && it.y >= -1e-6 })
    }

    @Test fun filletShrinksOnShortLegs() {
        val pts = listOf(Pt(0.0, 0.0), Pt(40.0, 0.0), Pt(40.0, 40.0), Pt(0.0, 40.0))
        val f = SdBarGeometry.filleted(pts, 100.0)
        assertEquals(pts.first(), f.first())
        assertEquals(pts.last(), f.last())
        assertTrue(f.all { it.x in -1e-6..40.0 + 1e-6 && it.y in -1e-6..40.0 + 1e-6 })
    }

    @Test fun filletLeavesStraightAndArcSamplesAlone() {
        val pts = listOf(Pt(0.0, 0.0), Pt(500.0, 0.0), Pt(1000.0, 0.0))
        assertEquals(pts, SdBarGeometry.filleted(pts, 50.0))
    }

    @Test fun bendMarksSitAtCornersPointingInside() {
        val bar = SdBar(mark = "B01", diameter = 12, shape = BarShape.L_SHAPE, quantity = 1,
            legs = listOf(Leg(1000.0), Leg(600.0)), bends = listOf(90.0))
        val m = SdBarGeometry.bendMarks(bar)
        assertEquals(1, m.size)
        assertEquals(1000.0, m[0].at.x, 1e-6)
        assertEquals(0.0, m[0].at.y, 1e-6)
        // جوّه الزاوية: لورا على X ولفوق على Y.
        assertTrue(m[0].inside.x < 0 && m[0].inside.y > 0)
        assertEquals(90.0, m[0].angle, 1e-9)
    }

    @Test fun drawnPointsBecomeBarWithRealLengthsAndAngles() {
        val bar = SdShapes.fromPolyline(listOf(Pt(0.0, 0.0), Pt(1000.0, 0.0), Pt(1000.0, 500.0)), "B01", 16, 1)!!
        assertEquals(listOf(1000.0, 500.0), bar.legs.map { it.length })
        assertEquals(listOf(90.0), bar.bends)
        // تعديل الطول والزاوية بيغيّر الشكل.
        val edited = SdShapes.setBend(SdShapes.setLeg(bar, 1, 800.0), 0, 135.0)
        val end = SdBarGeometry.path(edited).points.last()
        assertEquals(1000.0 + 800.0 * kotlin.math.cos(Math.toRadians(135.0)), end.x, 1e-6)
        assertEquals(800.0 * kotlin.math.sin(Math.toRadians(135.0)), end.y, 1e-6)
    }

    @Test fun barDescriptionAutoAndCustom() {
        val b = SdShapes.create(BarShape.STRAIGHT, "B01", 20, 13, Pt(0.0, 0.0))
        assertEquals("13T20", SdBarText.auto(b))
        val s = b.copy(spacing = 200.0)
        assertEquals("13T20 @200", SdBarText.description(s))
        assertEquals("LOWER 13T20", SdBarText.description(s.copy(description = "LOWER 13T20")))
        assertEquals("13T20 @200", SdBarText.description(s.copy(description = "  ")))
    }

    @Test fun crankEndGeometryAndFlip() {
        val b = SdShapes.create(BarShape.STRAIGHT, "B01", 12, 1, Pt(0.0, 0.0))
        val c = b.copy(legs = listOf(Leg(1000.0)), endHook = Hook(45.0, 300.0, HookType.CRANK, 200.0))
        val pts = SdBarGeometry.path(c).points
        // ميل لحد إزاحة 200 فوق، وبعدين موازي 300.
        assertEquals(200.0, pts.last().y, 1e-6)
        assertEquals(1000.0 + 200.0 + 300.0, pts.last().x, 1e-6)
        assertEquals("Up", SdBarGeometry.hookDirection(c, end = true))
        val f = c.copy(endHook = c.endHook!!.flipped())
        assertEquals(-200.0, SdBarGeometry.path(f).points.last().y, 1e-6)
        assertEquals("Down", SdBarGeometry.hookDirection(f, end = true))
        // التكسيح: الطول المفرود = الأضلاع + الميل + الامتداد − ثنيتين.
        val std = SdStandard()
        val cut = SdCutting.compute(c, std)
        assertEquals(CutStatus.OK, cut.status)
        val r = std.radiusFor(12)
        val expect = 1000.0 + 200.0 / kotlin.math.sin(Math.toRadians(45.0)) + 300.0 - 2 * SdCutting.deduction(45.0, r, 12.0)!!
        assertEquals(expect, cut.calculated!!, 1e-6)
    }

    @Test fun hookFlipChangesSide() {
        val b = SdShapes.create(BarShape.STRAIGHT, "B01", 16, 1, Pt(0.0, 0.0))
            .copy(legs = listOf(Leg(2000.0)), endHook = Hook.defaultHook(16))
        assertEquals("Up", SdBarGeometry.hookDirection(b, end = true))
        assertEquals("Down", SdBarGeometry.hookDirection(b.copy(endHook = b.endHook!!.flipped()), end = true))
        assertEquals(192.0, b.endHook!!.length, 1e-9)
    }

    @Test fun descriptionSitsUnderTheBarAndFollowsIt() {
        val b = SdShapes.create(BarShape.STRAIGHT, "B01", 16, 1, Pt(0.0, 0.0)).copy(legs = listOf(Leg(2000.0)))
        val a = SdBarText.anchor(b, 150.0)
        assertEquals(1000.0, a.x, 1e-6)
        assertEquals(-150.0, a.y, 1e-6)
        val moved = b.copy(origin = Pt(500.0, 500.0), labelOffset = Pt(100.0, -300.0))
        val a2 = SdBarText.anchor(moved, 150.0)
        assertEquals(1600.0, a2.x, 1e-6)
        assertEquals(200.0, a2.y, 1e-6)
    }

    private fun lBar(mark: String = "B01", q: Int = 4) = SdShapes.create(BarShape.STRAIGHT, mark, 16, q, Pt(0.0, 0.0))
        .copy(legs = listOf(Leg(1200.0), Leg(600.0)), bends = listOf(90.0), shape = BarShape.L_SHAPE)

    @Test fun copiesShareMarkShapeAndBbsRow() {
        val a = SdBarEntity("a", lBar(q = 4))
        val b = SdBarEntity("b", lBar(q = 6).copy(origin = Pt(3000.0, 0.0)))
        var doc = SdDocument(listOf(a, b))
        val rows = SdBbs.rows(doc)
        assertEquals(1, rows.size)
        assertEquals(10, rows[0].quantity)
        // تعديل الشكل في نسخة واحدة بيتطبّق على كل نسخ العلامة، والعدد لكل نسخة لوحده.
        doc = doc.replace(a.copy(bar = SdShapes.setLeg(a.bar, 0, 1500.0)))
        val bb = (doc.byId("b") as SdBarEntity).bar
        assertEquals(1500.0, bb.legs[0].length, 1e-9)
        assertEquals(6, bb.quantity)
        assertEquals(Pt(3000.0, 0.0), bb.origin)
        // تغيير العدد بس مش بيلمس التانية.
        doc = doc.replace((doc.byId("a") as SdBarEntity).let { it.copy(bar = it.bar.copy(quantity = 9)) })
        assertEquals(6, (doc.byId("b") as SdBarEntity).bar.quantity)
        assertEquals(15, SdBbs.rows(doc)[0].quantity)
    }

    @Test fun mirrorReflectsGeometryAndKeepsBounds() {
        val e = SdBarEntity("a", lBar())
        val before = SdBarGeometry.path(e.bar).bounds
        val m = SdTransform.mirrorBar(e, leftRight = true)
        val after = SdBarGeometry.path(m.bar)
        assertEquals(before.minX, after.bounds.minX, 1e-6)
        assertEquals(before.maxX, after.bounds.maxX, 1e-6)
        assertEquals(before.minY, after.bounds.minY, 1e-6)
        // كل نقطة = انعكاس نقطة من الأصل حوالين المحور الرأسي.
        val cx = before.center.x
        val orig = SdBarGeometry.path(e.bar).points.map { Pt(2 * cx - it.x, it.y) }
        for (p in after.points) assertTrue(orig.any { it.dist(p) < 1e-6 })
        assertTrue(SdMarks.sameShape(e.bar, m.bar))
        // مرتين = الأصل.
        val back = SdBarGeometry.path(SdTransform.mirrorBar(m, true).bar).points
        SdBarGeometry.path(e.bar).points.zip(back).forEach { (x, y) -> assertEquals(0.0, x.dist(y), 1e-6) }
        // فوق/تحت
        val v = SdBarGeometry.path(SdTransform.mirrorBar(e, false).bar)
        val cy = before.center.y
        val orig2 = SdBarGeometry.path(e.bar).points.map { Pt(it.x, 2 * cy - it.y) }
        for (p in v.points) assertTrue(orig2.any { it.dist(p) < 1e-6 })
    }

    @Test fun detailingAddsOneViewPerMarkOutsideBbs() {
        val doc = SdDocument(listOf(
            SdBarEntity("a", lBar("B01", 4)), SdBarEntity("b", lBar("B01", 6).copy(origin = Pt(3000.0, 0.0))),
            SdBarEntity("c", lBar("B02", 2).copy(diameter = 12, origin = Pt(0.0, 2000.0)))
        ))
        var n = 0
        val details = SdDetailing.create(doc) { "d${n++}" }
        assertEquals(2, details.size)
        assertTrue(details.all { it.bar.detail })
        val all = details.fold(doc) { d, e -> d.add(e) }
        val rows = SdBbs.rows(all)
        assertEquals(2, rows.size)
        assertEquals(10, rows.first { it.mark == "B01" }.quantity)
        // تحت الرسمة
        val drawingMinY = doc.entities.minOf { SdHit.bounds(it).minY }
        assertTrue(details.all { SdHit.bounds(it).maxY < drawingMinY })
        // مرة تانية مايتكررش
        assertEquals(0, SdDetailing.create(all) { "x" }.size)
        // التفريد بيكتب العدد الكلي وطول القص
        assertTrue(SdBarText.label(details[0].bar, all.quantityByMark()["B01"], all.standard).startsWith("10T16  L="))
    }

    @Test fun windowSelectsOnlyFullyInside() {
        val doc = SdDocument(listOf(
            SdLine("l1", Pt(0.0, 0.0), Pt(100.0, 0.0)),
            SdLine("l2", Pt(0.0, 0.0), Pt(5000.0, 0.0)),
            SdBarEntity("b", lBar().copy(origin = Pt(200.0, 200.0)))
        ))
        val ids = SdHit.inside(doc, Pt(-50.0, -50.0), Pt(2500.0, 2500.0))
        assertEquals(setOf("l1", "b"), ids.toSet())
    }

    // ═══════════════════════════════ Rebar sets / slabs / vertex edit

    private fun straight(len: Double, set: BarSet? = null) =
        SdBar(mark = "B01", diameter = 12, shape = BarShape.STRAIGHT, quantity = 1, legs = listOf(Leg(len)), set = set)

    @Test fun maxSpacingCountRoundsUp() {
        val s = BarSet(LayoutRule.MAX_SPACING, 150.0, 2, 3000.0)
        assertEquals(21, SdBarSets.count(s))          // 3000/150 = 20 spaces → 21 bars
        assertEquals(150.0, SdBarSets.actualSpacing(s), 1e-9)
        val s2 = s.copy(length = 3010.0)
        assertEquals(22, SdBarSets.count(s2))         // never exceed max spacing
        assertTrue(SdBarSets.actualSpacing(s2) <= 150.0)
    }

    @Test fun fixedNumberAndNumberWithSpacing() {
        val f = BarSet(LayoutRule.FIXED_NUMBER, 0.0, 5, 2000.0)
        assertEquals(5, SdBarSets.count(f)); assertEquals(500.0, SdBarSets.actualSpacing(f), 1e-9)
        val n = BarSet(LayoutRule.NUMBER_WITH_SPACING, 200.0, 6, 0.0)
        assertEquals(1000.0, SdBarSets.length(n), 1e-9)
    }

    @Test fun documentKeepsQuantityInSyncWithSet() {
        val e = SdBarEntity("b", straight(2000.0, BarSet(LayoutRule.MAX_SPACING, 200.0, 2, 1000.0)))
        var doc = SdDocument().add(e)
        assertEquals(6, (doc.byId("b") as SdBarEntity).bar.quantity)
        assertEquals(200.0, (doc.byId("b") as SdBarEntity).bar.spacing!!, 1e-9)
        val cur = doc.byId("b") as SdBarEntity
        doc = doc.replace(cur.copy(bar = cur.bar.copy(set = cur.bar.set!!.copy(spacing = 100.0))))
        assertEquals(11, (doc.byId("b") as SdBarEntity).bar.quantity)
        val row = SdBbs.rows(doc).single()
        assertEquals(11, row.quantity)
    }

    @Test fun setOffsetsAndPresentation() {
        val bar = SdBarSets.normalize(straight(2000.0, BarSet(LayoutRule.MAX_SPACING, 250.0, 2, 1000.0, 90.0, Presentation.FIRST_LAST)))
        val off = SdBarSets.offsets(bar)
        assertEquals(5, off.size)
        assertEquals(1000.0, off.last().y, 1e-6)   // perpendicular (Y) for a horizontal bar
        assertEquals(listOf(0, 4), SdBarSets.visible(bar))
        assertEquals(listOf(2), SdBarSets.visible(bar.copy(set = bar.set!!.copy(presentation = Presentation.MIDDLE))))
        val (a, b) = SdBarSets.line(bar)!!
        assertEquals(1000.0, a.x, 1e-6); assertEquals(1000.0, b.y - a.y, 1e-6)
        // rotated 90°: distribution goes to −X
        val rot = bar.copy(rotationDeg = 90.0)
        assertEquals(-1000.0, SdBarSets.offsets(rot).last().x, 1e-6)
    }

    @Test fun setBoundsAndHitIncludeLastBar() {
        val e = SdBarEntity("b", SdBarSets.normalize(straight(2000.0, BarSet(LayoutRule.MAX_SPACING, 250.0, 2, 1000.0))))
        assertEquals(1000.0, SdHit.bounds(e).maxY, 1e-6)
        assertTrue(SdHit.distance(Pt(500.0, 1000.0), e) < 1.0)
    }

    @Test fun labelHasLayerAndSpacing() {
        val bar = SdBarSets.normalize(straight(2000.0, BarSet(LayoutRule.MAX_SPACING, 150.0, 2, 3000.0))).copy(layer = "B1")
        assertEquals("21T12 @150 B1", SdBarText.description(bar))
        assertEquals("21T12 @150", SdBarText.label(bar, 21, SdStandard(), SdDisplay(labelWithLayer = false)))
    }

    @Test fun slabGeneratesCoveredBottomMesh() {
        val slab = SdPolyline("s", listOf(Pt(0.0, 0.0), Pt(5000.0, 0.0), Pt(5000.0, 4000.0), Pt(0.0, 4000.0)), true,
            SlabInfo(thickness = 200.0, cover = 25.0))
        val x = SdSlabs.generate(slab, slab.slab!!, true, SlabLayer.B1, 12, 150.0, SlabBarEnds.STRAIGHT, Presentation.FIRST_LAST, "B01")!!
        assertEquals(4950.0, x.legs.single().length, 1e-9)            // 5000 − 2×25
        // across = 4000 − 50 − 12 = 3938 → ceil(26.25)+1 = 28 bars
        assertEquals(28, x.quantity)
        assertEquals("B1", x.layer)
        val y = SdSlabs.generate(slab, slab.slab!!, false, SlabLayer.B2, 12, 200.0, SlabBarEnds.HOOKS, Presentation.ALL, "B02")!!
        assertEquals(3950.0, y.legs.single().length, 1e-9)
        assertEquals(150.0, y.startHook!!.length, 1e-9)                 // 200 − 2×25
        // Y bars distribute towards +X, inside the slab
        val last = SdBarSets.offsets(y).last()
        assertTrue(last.x > 0)
        val endX = y.origin.x + last.x
        assertTrue(endX <= 5000.0 - 25.0 + 1e-6)
    }

    @Test fun dragBendVertexUpdatesLegsAndAngle() {
        // L: 1000 → up 500
        val bar = SdBar(mark = "B01", diameter = 12, shape = BarShape.L_SHAPE, quantity = 1,
            legs = listOf(Leg(1000.0), Leg(500.0)), bends = listOf(90.0))
        val e = SdBarEntity("b", bar)
        val v = SdBarEdit.vertices(bar)
        assertEquals(3, v.size)
        assertEquals(1000.0, v[1].x, 1e-6)
        val moved = SdBarEdit.moveHandle(e, 1, Pt(1203.0, 0.0), SdDisplay())
        assertEquals(1200.0, moved.bar.legs[0].length, 1e-9)     // rounded to 10 mm
        assertEquals(2, moved.bar.legs.size)
        assertEquals(0.0, moved.bar.origin.x, 1e-6)
        // move the end point → second leg and the bend change
        val m2 = SdBarEdit.moveHandle(e, 2, Pt(1000.0 + 500.0 * kotlin.math.cos(Math.toRadians(60.0)), 500.0 * kotlin.math.sin(Math.toRadians(60.0))), SdDisplay())
        assertEquals(60.0, m2.bar.bends[0], 1e-9)
        assertEquals(500.0, m2.bar.legs[1].length, 1e-9)
    }

    @Test fun dragSetEndChangesLength() {
        val e = SdBarEntity("b", SdBarSets.normalize(straight(2000.0, BarSet(LayoutRule.MAX_SPACING, 200.0, 2, 1000.0))))
        val hs = SdBarEdit.handles(e.bar)
        assertEquals(3, hs.size)
        val m = SdBarEdit.moveHandle(e, 2, Pt(1000.0, 1604.0), SdDisplay())
        assertEquals(1600.0, m.bar.set!!.length, 1e-9)
        assertEquals(9, m.bar.quantity)
    }

    @Test fun hookKeepsWorldSideWhenVertexMovedOnMirroredBar() {
        val bar = SdBar(mark = "B01", diameter = 12, shape = BarShape.L_SHAPE, quantity = 1,
            legs = listOf(Leg(1000.0), Leg(500.0)), bends = listOf(90.0), endHook = Hook(90.0, 150.0), mirrored = true)
        val before = SdBarGeometry.path(bar).points.last()
        val v = SdBarEdit.vertices(bar)
        val m = SdBarEdit.moveHandle(SdBarEntity("b", bar), 0, v[0], SdDisplay())
        val after = SdBarGeometry.path(m.bar).points.last()
        assertEquals(before.x, after.x, 1.0); assertEquals(before.y, after.y, 1.0)
    }

    @Test fun detailingDropsSet() {
        val e = SdBarEntity("b", SdBarSets.normalize(straight(2000.0, BarSet(LayoutRule.MAX_SPACING, 200.0, 2, 1000.0))))
        val details = SdDetailing.create(SdDocument().add(e), null) { "d" }
        assertNull(details.single().bar.set)
    }
}
