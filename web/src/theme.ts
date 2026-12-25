import { createTheme, type CSSVariablesResolver, type MantineColorsTuple } from '@mantine/core';

// Teal tonal palette of the Android app (seed #006B5E, Material 3); index 7 = primary.
const teal: MantineColorsTuple = [
  '#e6fff9',
  '#b5fdee',
  '#78f8e2',
  '#58dbc6',
  '#34bfab',
  '#00a391',
  '#008777',
  '#006b5e',
  '#005046',
  '#003830',
];

// Dark surfaces of the app (surface #141817 … surfaceContainerHighest #353A38).
const dark: MantineColorsTuple = [
  '#e1e3e0',
  '#bfc9c4',
  '#89938f',
  '#5f6965',
  '#3f4945',
  '#353a38',
  '#2a2f2d',
  '#202423',
  '#1c201f',
  '#141817',
];

export const theme = createTheme({
  primaryColor: 'teal',
  primaryShade: { light: 7, dark: 3 },
  colors: { teal, dark },
  fontFamily: "'Figtree Variable', system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif",
  fontFamilyMonospace: 'ui-monospace, SFMono-Regular, Menlo, monospace',
  headings: {
    fontFamily: "'Figtree Variable', system-ui, sans-serif",
    fontWeight: '700',
  },
  radius: { xs: '8px', sm: '10px', md: '14px', lg: '20px', xl: '28px' },
  defaultRadius: 'md',
  cursorType: 'pointer',
  autoContrast: true,
});

export const cssVariablesResolver: CSSVariablesResolver = () => ({
  variables: {},
  light: {
    '--mantine-color-body': '#f5faf7',
    '--mcas-surface': '#f5faf7',
    '--mcas-surface-container-low': '#eff5f1',
    '--mcas-surface-container': '#e9efec',
    '--mcas-surface-container-high': '#e3eae6',
    '--mcas-on-surface-variant': '#3f4945',
    // Something to notice, as text: readable on both surfaces, unlike the plain orange.
    '--mcas-notice': '#b3450b',
    '--mcas-outline-variant': '#bfc9c4',
    '--mcas-card': '#ffffff',
  },
  dark: {
    '--mantine-color-body': '#141817',
    '--mcas-surface': '#141817',
    '--mcas-surface-container-low': '#1c201f',
    '--mcas-surface-container': '#202423',
    '--mcas-surface-container-high': '#2a2f2d',
    '--mcas-on-surface-variant': '#bfc9c4',
    '--mcas-notice': '#ffa94d',
    '--mcas-outline-variant': '#3f4945',
    '--mcas-card': '#1c201f',
  },
});
