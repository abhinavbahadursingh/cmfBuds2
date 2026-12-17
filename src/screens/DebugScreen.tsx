/**
 * Debug log: every frame sent and received in hex, with a share button. Owner: screens (M1).
 */
import React, { useCallback } from 'react';
import { FlatList, Share, StyleSheet, Text, View } from 'react-native';
import { useDebugFrames, type DebugFrame } from '../native';
import { Button } from '../ui/components';
import { colors, spacing, type } from '../ui/theme';

const ARROW: Record<DebugFrame['direction'], string> = {
  tx: '→',
  rx: '←',
  info: '·',
  error: '!',
};

function time(ts: number): string {
  const d = new Date(ts);
  const pad = (n: number, w = 2) => String(n).padStart(w, '0');
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(
    d.getSeconds(),
  )}.${pad(d.getMilliseconds(), 3)}`;
}

export function formatFrame(f: DebugFrame): string {
  const parts = [time(f.timestamp), ARROW[f.direction]];
  if (f.command) {
    parts.push(f.command);
  }
  if (f.note) {
    parts.push(f.note);
  }
  if (f.hex) {
    parts.push(`[${f.hex}]`);
  }
  return parts.join(' ');
}

export default function DebugScreen() {
  const { frames, clear } = useDebugFrames();

  const share = useCallback(() => {
    Share.share({
      title: 'BudDeck debug log',
      message: frames.map(formatFrame).join('\n') || '(empty log)',
    }).catch(() => {});
  }, [frames]);

  return (
    <View style={styles.root}>
      <View style={styles.toolbar}>
        <Button label="Share" onPress={share} />
        <Button kind="secondary" label="Clear" onPress={clear} />
        <Text style={[type.caption, styles.count]}>{frames.length} lines</Text>
      </View>
      <FlatList
        data={frames}
        keyExtractor={(_, i) => String(i)}
        renderItem={({ item }) => (
          <Text
            selectable
            style={[
              styles.line,
              item.direction === 'tx' && { color: colors.accent },
              item.direction === 'error' && { color: colors.danger },
              item.direction === 'info' && { color: colors.textMuted },
            ]}
          >
            {formatFrame(item)}
          </Text>
        )}
        ListEmptyComponent={
          <Text style={[type.caption, styles.empty]}>
            No frames yet. Connect to see traffic.
          </Text>
        }
      />
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: colors.background },
  toolbar: {
    flexDirection: 'row',
    gap: spacing.sm,
    padding: spacing.md,
    alignItems: 'center',
  },
  count: { marginLeft: 'auto' },
  line: { ...type.mono, paddingHorizontal: spacing.md, paddingVertical: 2 },
  empty: { padding: spacing.lg },
});
