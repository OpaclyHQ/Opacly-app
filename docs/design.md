# OPACLY Design System

## Overview
OPACLY utilizes a premium **Liquid Glass** and **Swiss-Modern** design language. The UI prioritizes visual hierarchy, accessibility, and fluid interactions without sacrificing performance.

## Core Elements
- **Liquid Glass System:** Utilization of backdrop blurs (`backdrop-blur-md`, `backdrop-blur-xl`), semi-transparent surfaces, and border glows to create depth against the application's background.
- **Colors:**
  - `background`: Core application canvas.
  - `surface-default`: Glass cards and containers.
  - `interactive-default`: Primary action color (buttons, active states).
  - `text-primary`, `text-secondary`, `text-tertiary`: High contrast typographic hierarchy.
  - `error`, `success`, `warning`: Semantic feedback.
- **Typography:**
  - Swiss-Modern approach. Clean sans-serif fonts for UI, with distinct weights for headings (`font-heading`) and body text to maintain clear visual hierarchy.
- **Spacing & Radius:**
  - Standardized spacing scale based on Tailwind defaults.
  - Generous border radiuses (`rounded-2xl`, `rounded-3xl`, `rounded-full`) to soften the interface and align with modern OS aesthetics.

## Components
- **Cards (GlassCard):** Semi-transparent, blurred backgrounds with subtle borders and shadows to elevate content.
- **Inputs & Forms:** Accessible form fields with clear focus states, validation feedback, and high contrast text.
- **Buttons (GlassButton):** Interactive elements utilizing the Liquid Glass effect, border glows, and scale animations on click.
- **Navigation:** Bottom floating navigation bars for mobile, sidebars or top navigation for desktop, ensuring ease of reach.

## Interaction & Accessibility
- **Responsive Behavior:** Mobile-first design scaling up to desktop dashboards using CSS Grid and Flexbox.
- **Animations:** Powered by Framer Motion. Layout transitions, list population staggers, and button press feedback.
- **Reduced Motion:** Respects `prefers-reduced-motion` OS settings by disabling or minimizing layout shifts and scaling.
- **Accessibility:** Radix UI primitives provide accessible foundational components. ARIA labels, focus management, and keyboard navigation are enforced.
- **Glow System:** Active states and notifications utilize subtle box-shadows or border glows to draw attention naturally without aggressive high-contrast blocks.
