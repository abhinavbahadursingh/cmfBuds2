/**
 * Sound: EQ presets, custom EQ with three sliders (-6..+6 dB), bass level 1..5, low lag.
 * Unlimited named custom EQs saved on the phone; the buds hold one, so applying writes it.
 *
 * Owner: screens (M2). Contract: BudDeck.setEqPreset / setCustomEq / setBassBoost / setLowLag /
 * restoreOriginalEq and the custom EQ library (listCustomEqs, createCustomEq, applyCustomEq, ...).
 * Use useCustomEqs() from src/native for the list.
 */
import React from 'react';
import { NotBuilt, Screen } from '../ui/components';

export default function SoundScreen() {
  return (
    <Screen>
      <NotBuilt
        milestone="M2"
        what="EQ, bass boost and low lag"
        owner="screens"
      />
    </Screen>
  );
}
