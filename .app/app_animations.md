# OPACLY Animations

- **Framer Motion Equivalents:** 
  - Page transitions: Fade in + slight Y-axis slide (e.g., `y: 10 -> 0`).
  - Lists: Staggered fade-ins.
  - Modals: Scale up from 0.95 and fade in.
- **Mobile Translation:** Use native navigation transitions. Use Reanimated (React Native) or native CoreAnimation/ValueAnimator for micro-interactions (button press scaling).
