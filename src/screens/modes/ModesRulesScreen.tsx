/**
 * Modes and rules.
 *  - Modes (M4): list, apply, edit (noise, EQ, bass, low lag, all 8 gesture slots), create from
 *    current, delete. Four editable examples ship: Commute, Office, Gaming, Calls.
 *  - Rules (M5): "When X, apply mode Y", ordered top to bottom, first match wins; pause switch.
 *    Ask for usage access (openUsageAccessSettings) only when an app rule is added.
 *
 * Owner: modes and rules (this folder: src/screens/modes/). Contract: useModes(), useRules(),
 * BudDeck.applyMode / createMode / createModeFromCurrent / updateMode / deleteMode,
 * BudDeck.createRule / updateRule / deleteRule / reorderRules / setRulesPaused / listInstalledApps.
 * Try it against fake buds (Device tab → Switch to fake buds): the fakes are fully working.
 */
import React from 'react';
import { NotBuilt, Screen } from '../../ui/components';

export default function ModesRulesScreen() {
  return (
    <Screen>
      <NotBuilt milestone="M4" what="Saved modes" owner="modes and rules" />
      <NotBuilt milestone="M5" what="Automatic rules" owner="modes and rules" />
    </Screen>
  );
}
