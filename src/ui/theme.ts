/** Shared look. Owner: screens. Dark only for now. */
export const colors = {
  background: '#0E0F11',
  surface: '#191B1F',
  surfaceRaised: '#23262B',
  border: '#2E3238',
  text: '#F2F3F5',
  textMuted: '#9AA0A8',
  accent: '#E8C547',
  accentText: '#141414',
  danger: '#FF6B6B',
  success: '#5BD08A',
} as const;

export const spacing = { xs: 4, sm: 8, md: 12, lg: 16, xl: 24 } as const;

export const radius = { sm: 8, md: 12, lg: 20, pill: 999 } as const;

export const type = {
  title: { fontSize: 22, fontWeight: '700' as const, color: colors.text },
  heading: { fontSize: 16, fontWeight: '600' as const, color: colors.text },
  body: { fontSize: 15, color: colors.text },
  caption: { fontSize: 13, color: colors.textMuted },
  mono: { fontFamily: 'monospace', fontSize: 12, color: colors.text },
};
