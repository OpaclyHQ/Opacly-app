# Webapp Full Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Redesign the entire OPACLY webapp with an elevated Swiss-Modern/Liquid Glass aesthetic, new high-craft typography (Geist + Inter + tabular figures), Apple-grade fluid spring animations, and peak mobile ergonomics across all viewports.

**Architecture:** Systematic styling and component upgrade using established tokens in `src/styles/tokens.css` and `src/styles/theme.js`, enhancing core primitives (`GlassCard`, `Button`, `Input`, `NavBar`), polishing the public landing page components (`HeroSection`, `FeaturesSection`, `HowItWorksSection`, `WaitlistSection`, `FAQSection`, `Footer`), and optimizing Driver/Vendor dashboards for mobile-first native feel.

**Tech Stack:** React 18, Tailwind CSS, Framer Motion, Radix UI, Lucide Icons, Vite.

**Spec / Directives:** `AGENTS.md`, `docs/architecture.md`, `docs/design.md`.

## Global Constraints
- Preserve 100% of business logic: no mock data, no alterations to `RecoveryManager`, `opaclyClient`, `db.ts`, or backend APIs.
- Work with existing Tailwind CSS and styling variables; no new external npm dependencies.
- Respect `prefers-reduced-motion` across all motion components.
- Enforce 16px minimum font size on mobile inputs to eliminate iOS Safari zoom jumps.
- Maintain minimum 44×44px touch targets on mobile touch surfaces.
- Ensure strict zero root pollution.

---

### Task 1: Viewport & Core Foundation (HTML, Fonts, Global CSS & Tokens)
- [ ] Update `index.html`:
  - Add `viewport-fit=cover` to meta viewport.
  - Fix theme-color to brand `#090B10` (Dark) and `#0D9488` (Teal), eliminating stray `#7C4DFF`.
  - Update SVG favicon accent to precision teal `#0D9488`.
  - Ensure Geist font loading is robust.
- [ ] Refine `src/index.css`:
  - Eliminate anti-pattern `body { user-select: none }` to allow text selection on data/content; scope `select-none` to interactive buttons/cards.
  - Add native mobile fixes: `-webkit-tap-highlight-color: transparent`, `touch-action: manipulation`.
  - Add safe-area utility classes (`safe-top`, `safe-bottom`, `safe-x`).
  - Add `.tabular-nums` support and enhanced double-bezel glass surface utilities.
- [ ] Update `src/styles/tokens.css`:
  - Ensure specular top highlights (`--glass-highlight`) and crisp rim edges (`--glass-edge`) have high-definition contrast in both light and dark modes.

### Task 2: Core UI Primitives Upgrade (Glass, Button, Input, Navbar)
- [ ] Upgrade `src/components/ui/glass.jsx`:
  - Implement Double-Bezel (Doppelrand) container option with outer rim and inner core.
  - Fine-tune Framer Motion hover and active spring physics (`type: "spring", stiffness: 400, damping: 25`).
- [ ] Upgrade `src/components/ui/button.jsx`:
  - Implement nested "button-in-button" trailing icon architecture.
  - Implement tactile `active:scale-[0.98]` micro-feedback on pointer-down.
  - Ensure minimum 44px touch target on mobile with `touch-action: manipulation`.
- [ ] Upgrade `src/components/ui/input.jsx`:
  - Ensure 16px text size (`text-base`) on mobile to prevent iOS Safari auto-zoom.
  - Add clear focus ring and subtle glass refraction background.
- [ ] Upgrade `src/components/ui/tubelight-navbar.tsx`:
  - Enhance floating pill navigation with spring-animated layout indicator (`type: "spring", stiffness: 350, damping: 30`).
  - Optimize bottom placement on mobile with `env(safe-area-inset-bottom)`.

### Task 3: Public Landing Page Redesign
- [ ] Redesign `src/components/opacly/HeroSection.jsx`:
  - Apply the `gpt-taste` 2-Line Hero Iron Rule (`text-wrap: balance`, 2 lines max on desktop).
  - Add refined pill badge and dual CTA with nested icon circle.
  - Refine telemetry trust strip with tabular numerical accents and clean iconography.
- [ ] Redesign `src/components/opacly/FeaturesSection.jsx`:
  - Transform feature grid into an Asymmetric Bento Grid (`col-span-12 xl:col-span-6`, `col-span-6 xl:col-span-3`).
  - Implement double-bezel cards with glowing border ambient light and staggered scroll reveals.
- [ ] Redesign `src/components/opacly/HowItWorksSection.jsx`:
  - Enhance timeline step sequence with connected vertical/horizontal progress guides.
  - Add high-contrast step badges in `Geist` tabular font.
- [ ] Redesign `src/components/opacly/WaitlistSection.jsx`:
  - Polish the conversion card with double-bezel glass frame, input focus states, and tactile submit button.
- [ ] Redesign `src/components/opacly/FAQSection.jsx`:
  - Clean up accordion with smooth height animation via Framer Motion and tactile toggle indicators.
- [ ] Redesign `src/components/opacly/Footer.jsx`:
  - Clean up footer typography, social link pills, and copyright telemetry indicator.

### Task 4: Portals Mobile Polish (Customer & Vendor Dashboards)
- [ ] Fix typographic class typos across `CustomerDashboard.jsx`, `VendorDashboard.jsx`, and views (`text-text-interactive-default` -> `text-text-primary` / `text-interactive-default`).
- [ ] Enhance mobile navigation in `CustomerDashboard.jsx`:
  - Floating bottom quick-nav bar for mobile drivers with safe-area bottom inset.
  - Smooth spring-based slide-over menu with backdrop blur.
  - Apply `tabular-nums` to wallet balances, timers, booking rates, and vehicle plates.
- [ ] Enhance mobile experience in `VendorDashboard.jsx`:
  - Smooth mobile quick-tabs for Bays, Bookings, Overview, and Payouts.
  - Apply `tabular-nums` to revenue metrics, spot counts, and timestamps.

### Task 5: Verification & Paper Trail
- [ ] Run syntax, lint, and build verification checks.
- [ ] Append a detailed timestamped entry to `docs/context.md` logging all audited skills, file modifications, and design decisions.
