package com.example.ui.preview.docx

import com.example.core.format.DocxDoubleTapStateMachine
import com.example.core.format.DocxZoomPolicy
import com.example.core.format.DoubleTapActionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocxNativeZoomPolicyTest {
    @Test fun nativeScaleStartsAtOneHundredPercent() {
        assertEquals(1f, DocxZoomPolicy.DEFAULT_ZOOM)
        assertEquals(100, DocxZoomPolicy.defaultPercent())
        assertEquals(1f, DocxZoomPolicy.coerce(1f))
    }

    @Test fun nativeChromiumScalesAreSanitizedToViewportBounds() {
        assertEquals(.5f, DocxZoomPolicy.coerce(.1f), .001f)
        assertEquals(10f, DocxZoomPolicy.coerce(12f), .001f)
        assertEquals(1f, DocxZoomPolicy.coerce(Float.NaN), .001f)
        assertEquals(1f, DocxZoomPolicy.coerce(Float.POSITIVE_INFINITY), .001f)
    }

    @Test fun doubleTapTargetTogglesBetweenFitAndZoomedIn() {
        assertEquals(4f, DocxZoomPolicy.doubleTapTarget(1f), .001f)
        assertEquals(4f, DocxZoomPolicy.doubleTapTarget(1.49f), .001f)
        assertEquals(1f, DocxZoomPolicy.doubleTapTarget(1.5f), .001f)
        assertEquals(1f, DocxZoomPolicy.doubleTapTarget(4f), .001f)
    }

    @Test fun doubleTapStateMachineRequiresReadinessAndPlansToggles() {
        val sm = DocxDoubleTapStateMachine("doc-1")
        assertFalse(sm.snapshot().isReadyForDoubleTap)
        assertNull(sm.planDoubleTap(1f))

        sm.onPageFinished()
        sm.onDocumentLoaded(1f)
        assertTrue(sm.snapshot().isReadyForDoubleTap)

        val firstPlan = sm.planDoubleTap(1f)
        assertNotNull(firstPlan)
        assertEquals(DoubleTapActionMode.INITIALIZE_THEN_ZOOM, firstPlan!!.mode)
        assertEquals(4f, firstPlan.targetRelativeZoom, 0.001f)

        sm.completeDoubleTap(firstPlan.targetRelativeZoom)
        assertTrue(sm.snapshot().initialized)
        assertEquals(4f, sm.snapshot().currentRelativeZoom, 0.001f)

        val zoomOutPlan = sm.planDoubleTap(4f)
        assertNotNull(zoomOutPlan)
        assertEquals(DoubleTapActionMode.FOCAL_ZOOM, zoomOutPlan!!.mode)
        assertEquals(1f, zoomOutPlan.targetRelativeZoom, 0.001f)
    }

    @Test fun doubleTapStateMachineResetClearsStateForNewDocument() {
        val sm = DocxDoubleTapStateMachine("doc-a")
        sm.onPageFinished()
        sm.onDocumentLoaded(1f)
        sm.onAnchorSpaceInitialized()
        sm.onScaleUpdated(2.5f)
        assertTrue(sm.snapshot().isReadyForDoubleTap)

        sm.reset("doc-b")
        val snap = sm.snapshot()
        assertEquals("doc-b", snap.documentKey)
        assertFalse(snap.isReadyForDoubleTap)
        assertFalse(snap.initialized)
        assertEquals(1f, snap.currentRelativeZoom, 0.001f)
    }
}
