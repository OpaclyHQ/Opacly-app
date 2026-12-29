# Third-Party Software Notices and Attribution

Copyright © 2026–Present OPACLY. All Rights Reserved.

OPACLY is built using and integrating several high-quality open-source third-party software libraries. This document contains required copyright notices, licensing terms, and attributions for these libraries in compliance with their respective licenses.

---

## 📋 Dependency Licensing Matrix

OPACLY utilizes the following third-party dependencies. All packages are used under their standard, non-copyleft open-source licenses (primarily MIT, Apache 2.0, or BSD):

| Library Name | License Type | Primary Purpose | Home Page / Repository |
| :--- | :--- | :--- | :--- |
| **React** | MIT | Component Rendering Engine | https://react.dev |
| **React DOM** | MIT | Browser DOM Binding | https://react.dev |
| **React Router DOM** | MIT | Client-Side Routing | https://reactrouter.com |
| **Framer Motion** | MIT | Fluid Layout & Page Animations | https://github.com/framer/motion |
| **Recharts** | MIT | Analytics Charts & Data Visualization | https://recharts.org |
| **Radix UI Primitive Suite** | MIT | Headless Accessibility Components | https://www.radix-ui.com |
| **Lucide React** | ISC | Modern Vector Typography & Icons | https://lucide.dev |
| **Date-Fns** | MIT | Modern Date/Time Utilities | https://date-fns.org |
| **Lodash** | MIT | Robust Javascript Utility Functions | https://lodash.com |
| **Moment** | MIT | Legacy Date Parsing Utilities | https://momentjs.com |
| **Zod** | MIT | TypeScript-First Schema Validation | https://zod.dev |
| **Stripe React SDK** | MIT | Secure Checkout & Wallet Gateway | https://stripe.com |
| **Tailwind CSS** | MIT | CSS Styling Utility Engine | https://tailwindcss.com |
| **FastAPI** | MIT | High-Performance Backend Core | https://fastapi.tiangolo.com |
| **SQLAlchemy** | MIT | Database Object-Relational Mapper | https://www.sqlalchemy.org |
| **Pydantic** | MIT | Python Data Schema Validations | https://docs.pydantic.dev |
| **Python JOSE** | MIT | Cryptographic JWT Handlers | https://github.com/mpdavis/python-jose |
| **argon2-cffi** | MIT | Memory-Hard Argon2id Password Hashing | https://github.com/hynek/argon2-cffi |

### Android Client Dependencies (`io.opacly.app`)

| Library / Asset Name | License Type | Primary Purpose | Home Page / Repository |
| :--- | :--- | :--- | :--- |
| **Kotlin & Kotlinx Coroutines** | Apache-2.0 | Language & Async Concurrency | https://kotlinlang.org |
| **AndroidX Jetpack Compose / Material 3** | Apache-2.0 | Declarative UI Framework | https://developer.android.com/compose |
| **AndroidX Room / Lifecycle / Navigation / Biometric / CameraX** | Apache-2.0 | Persistence, Lifecycle, Auth, Camera | https://developer.android.com/jetpack |
| **Retrofit & OkHttp & Moshi** | Apache-2.0 | Networking & JSON Serialization | https://square.github.io/okhttp/ |
| **Conscrypt (`2.10.0`)** | Apache-2.0 | TLS 1.3 & Hybrid PQC (`X25519MLKEM768`) | https://github.com/google/conscrypt |
| **ZXing Core (`3.5.3`)** | Apache-2.0 | QR Code Decoding | https://github.com/zxing/zxing |
| **Coil Compose** | Apache-2.0 | Image Loading | https://coil-kt.github.io/coil/ |
| **glass-icon-reveal** *(shader/timeline port)* | MIT | Liquid Glass Logo Reveal GLSL/Spring Logic | https://github.com/zanwei/glass-icon-reveal |
| **Mappls Android SDK** | Proprietary (Mappls Terms) | Interactive Map & SDK Integration | https://www.mappls.com |
| **Google Play Services Location / Firebase App Check** | Proprietary (Google Terms) | Location & App Check | https://developers.google.com/android |

---

## 📜 Full License Texts (Attributions)

### 1. The MIT License (MIT)
*Applies to: React, React-DOM, React-Router-DOM, Framer Motion, Recharts, Radix UI, Date-Fns, Lodash, Moment, Zod, Stripe React SDK, Tailwind CSS, FastAPI, SQLAlchemy, Pydantic, Python-JOSE, argon2-cffi, glass-icon-reveal.*

```
Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
```

### 2. The ISC License (ISC)
*Applies to: Lucide React.*

```
Permission to use, copy, modify, and/or distribute this software for any purpose with or without fee is hereby granted, provided that the above copyright notice and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.
```

### 3. The Simplified BSD License (3-Clause)
*Applies to: Third-party BSD-licensed components as applicable.*

```
Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following disclaimer in the documentation and/or other materials provided with the distribution.

3. Neither the name of the copyright holder nor the names of its contributors may be used to endorse or promote products derived from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

---

## 📈 Future Dependency Tracking Policy
Before introducing any new library to the OPACLY codebase, contributors must:
1. Ensure the package operates under a permissive license (e.g., MIT, BSD, Apache 2.0, ISC).
2. Avoid packages licensed under copyleft regimes (GPL, AGPL, LGPL) unless explicit organizational approval is acquired in writing.
3. Append any newly integrated packages to this licensing matrix.
