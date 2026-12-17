/**
 * Gestures: left/right tabs, four rows each, every row opens an action picker.
 * "Copy to other ear" and "Reset to default" buttons. Experimental switch for
 * combinations outside OFFICIAL_ACTIONS (write, read back, restore on mismatch: Kotlin does this).
 * No single-tap row: there is no known slot for it.
 *
 * Owner: screens (M2). Contract: BudDeck.setGesture / copyGesturesToOtherEar / resetGestures /
 * setExperimentalGestures; labels and allowed actions in src/native/labels.ts.
 */
import React from 'react';
import { NotBuilt, Screen } from '../ui/components';

export default function GesturesScreen() {
  return (
    <Screen>
      <NotBuilt milestone="M2" what="Gestures per ear" owner="screens" />
    </Screen>
  );
}
