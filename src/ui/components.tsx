/** Small shared building blocks. Owner: screens. */
import React from 'react';
import {
  ActivityIndicator,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
  type ViewStyle,
} from 'react-native';
import { colors, radius, spacing, type } from './theme';

export function Screen({
  children,
  scroll = true,
}: {
  children: React.ReactNode;
  scroll?: boolean;
}) {
  if (!scroll) {
    return <View style={styles.screen}>{children}</View>;
  }
  return (
    <ScrollView
      style={styles.screen}
      contentContainerStyle={styles.screenContent}
    >
      {children}
    </ScrollView>
  );
}

export function Card({
  children,
  style,
}: {
  children: React.ReactNode;
  style?: ViewStyle;
}) {
  return <View style={[styles.card, style]}>{children}</View>;
}

export function SectionTitle({ children }: { children: React.ReactNode }) {
  return <Text style={styles.sectionTitle}>{children}</Text>;
}

export function Button({
  label,
  onPress,
  kind = 'primary',
  busy = false,
  disabled = false,
}: {
  label: string;
  onPress: () => void;
  kind?: 'primary' | 'secondary' | 'danger';
  busy?: boolean;
  disabled?: boolean;
}) {
  const off = disabled || busy;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled: off, busy }}
      onPress={onPress}
      disabled={off}
      style={({ pressed }) => [
        styles.button,
        kind === 'primary' && styles.buttonPrimary,
        kind === 'secondary' && styles.buttonSecondary,
        kind === 'danger' && styles.buttonDanger,
        (pressed || off) && styles.dim,
      ]}
    >
      {busy ? (
        <ActivityIndicator
          color={kind === 'primary' ? colors.accentText : colors.text}
        />
      ) : (
        <Text
          style={[
            styles.buttonText,
            kind === 'primary' && { color: colors.accentText },
          ]}
        >
          {label}
        </Text>
      )}
    </Pressable>
  );
}

/** Placeholder body for screens whose milestone is not built yet. */
export function NotBuilt({
  milestone,
  what,
  owner,
}: {
  milestone: string;
  what: string;
  owner: string;
}) {
  return (
    <Card>
      <Text style={type.heading}>{what}</Text>
      <Text style={[type.caption, styles.gapTop]}>
        Coming in {milestone}. Owner: {owner}.
      </Text>
    </Card>
  );
}

export function ErrorText({ message }: { message: string | null }) {
  if (!message) {
    return null;
  }
  return <Text style={styles.error}>{message}</Text>;
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.background },
  screenContent: { padding: spacing.lg, gap: spacing.lg },
  card: {
    backgroundColor: colors.surface,
    borderRadius: radius.md,
    padding: spacing.lg,
    gap: spacing.sm,
  },
  sectionTitle: {
    ...type.caption,
    textTransform: 'uppercase',
    letterSpacing: 1,
  },
  button: {
    minHeight: 48,
    borderRadius: radius.pill,
    paddingHorizontal: spacing.xl,
    alignItems: 'center',
    justifyContent: 'center',
  },
  buttonPrimary: { backgroundColor: colors.accent },
  buttonSecondary: {
    backgroundColor: colors.surfaceRaised,
    borderWidth: 1,
    borderColor: colors.border,
  },
  buttonDanger: { backgroundColor: colors.danger },
  buttonText: { ...type.body, fontWeight: '600' },
  dim: { opacity: 0.6 },
  gapTop: { marginTop: spacing.xs },
  error: { color: colors.danger, fontSize: 14 },
});
