package com.example.nativegallery.data

import com.example.nativegallery.ui.*
import org.junit.Assert.*
import org.junit.Test

class PhotoEditorStateTest {
    @Test fun sliderGesturesMakeOneUndoStepAndNewEditsClearRedo() {
        val state=PhotoEditorState()
        repeat(20) {state.updateInteraction(state.recipe.copy(adjustments=PhotoAdjustments(brightness=it/20f)))}
        state.finishInteraction()
        val edited=state.recipe
        state.undo();assertEquals(PhotoEditRecipe(),state.recipe);assertTrue(state.canRedo)
        state.redo();assertEquals(edited,state.recipe)
        state.undo();state.commit(state.recipe.copy(filter=PhotoEditFilter.Mono));assertFalse(state.canRedo)
    }
    @Test fun cropCancellationRestoresItsEntryStateWithoutAddingAnEdit() {
        val state=PhotoEditorState()
        state.updateInteraction(state.recipe.copy(rotationDegrees=90,flipHorizontal=true))
        state.cancelInteraction();assertEquals(PhotoEditRecipe(),state.recipe);assertFalse(state.canUndo)
    }
    @Test fun adjustmentRangesClampAndEraserRemovesOnlyTheTouchedMark() {
        for(control in PhotoAdjustment.entries) {
            assertEquals(control.range.endInclusive,control.value(control.apply(PhotoAdjustments(),999f)),.0001f)
            assertEquals(control.range.start,control.value(control.apply(PhotoAdjustments(),-999f)),.0001f)
        }
        val first=PhotoEditStroke(listOf(NormalizedEditPoint(.1f,.1f),NormalizedEditPoint(.5f,.5f)))
        val second=PhotoEditStroke(listOf(NormalizedEditPoint(.7f,.7f),NormalizedEditPoint(.9f,.9f)))
        assertEquals(listOf(second),erasePhotoMarks(listOf(first,second),NormalizedEditPoint(.3f,.3f)))
    }
}
