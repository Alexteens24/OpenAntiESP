package dev.openantiesp.paper.packet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import org.junit.jupiter.api.Test;

final class PresentationBoundaryListenerTest {
    @Test
    void onlyActualBlockDiggingActionsUseThePacketPosition() {
        assertTrue(PresentationBoundaryListener.isBlockDiggingAction(DiggingAction.START_DIGGING));
        assertTrue(PresentationBoundaryListener.isBlockDiggingAction(DiggingAction.CANCELLED_DIGGING));
        assertTrue(PresentationBoundaryListener.isBlockDiggingAction(DiggingAction.FINISHED_DIGGING));

        assertFalse(PresentationBoundaryListener.isBlockDiggingAction(DiggingAction.DROP_ITEM_STACK));
        assertFalse(PresentationBoundaryListener.isBlockDiggingAction(DiggingAction.DROP_ITEM));
        assertFalse(PresentationBoundaryListener.isBlockDiggingAction(DiggingAction.RELEASE_USE_ITEM));
        assertFalse(PresentationBoundaryListener.isBlockDiggingAction(DiggingAction.SWAP_ITEM_WITH_OFFHAND));
        assertFalse(PresentationBoundaryListener.isBlockDiggingAction(DiggingAction.STAB));
    }
}
