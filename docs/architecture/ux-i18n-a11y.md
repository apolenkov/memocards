# UX / i18n / a11y

## Mobile-first
- Breakpoints: 768px (primary), 1024px (desktop), 1280px (large).
- Touch targets ≥ 44x44px, spacing ≥ 8px.

## Theming
- Use Lumo tokens only; avoid custom hardcoded colors.

## i18n
- All UI strings via `getTranslation(...)`; no hardcoded text.

## Accessibility
- WCAG 2.1 AA targets; keyboard navigation; sufficient contrast.

## Not implemented
- PWA: no web manifest, no service worker and no offline page. Production runs over HTTPS.
- Accessibility is a target (WCAG 2.1 AA), not an audited result; there are no automated accessibility tests.
