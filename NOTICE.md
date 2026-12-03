# Resona — third-party notices

Resona includes the following open-source libraries. Each is used under the
licence shown; none of them collect or transmit data on their own.

| Library | Version (pinned in `gradle/libs.versions.toml`) | Licence |
|---------|--------------------------------------------------|---------|
| AndroidX Core / Activity / AppCompat | (per AGP 8.13.2) | Apache 2.0 |
| Jetpack Compose / Material3 | (Compose BOM 2026.03.01) | Apache 2.0 |
| Media3 (ExoPlayer) | 1.10.1 | Apache 2.0 |
| Room | 2.8.4 | Apache 2.0 |
| OkHttp | (transitive) | Apache 2.0 |
| kotlinx-serialization | (Kotlin 2.2.21) | Apache 2.0 |
| kotlinx-coroutines | 1.10.2 | Apache 2.0 |

Full transitive lists are reproducible from `./gradlew :app:dependencies`.

### Resona Server (`server/`)

| Library | Version (pinned in `gradle/libs.versions.toml`) | Licence |
|---------|--------------------------------------------------|---------|
| Ktor (server core, CIO) | 3.6.1 | Apache 2.0 |
| sqlite-jdbc | 3.54.1.0 | Apache 2.0 |
| jBCrypt | 0.4 | ISC-style (BSD) |
| SLF4J simple | 2.0.19 | MIT |

Full transitive lists are reproducible from `./gradlew :server:server:dependencies`.

The Docker image also bundles `yt-dlp` (Unlicense) and `ffmpeg` (LGPL/GPL, depending on
the distribution build). They run as separate programs and are not linked into Resona.

## Resona itself

Resona is split between two licences:

| Part | Paths | Licence |
|------|-------|---------|
| Apps and shared libraries (Android app, design system, player, data, sync, provider, model, build and packaging files) | everything **outside** `server/` | Apache License 2.0, see [`LICENSE`](LICENSE) |
| Resona Server (scanner, lyrics, metadata, HTTP server, web player and dashboard) | everything **inside** `server/` | GNU Affero General Public License v3.0, see [`server/LICENSE`](server/LICENSE) |

The server builds on the Apache-licensed `core:model` and `core:provider` modules; Apache 2.0
code may be used in an AGPL-3.0 work, and the combined server is distributed under AGPL-3.0.
The apps never depend on `server:*` modules, so they stay Apache 2.0.

Copyright (c) Resona contributors.

Apps and shared libraries: licensed under the Apache License, Version 2.0 (the "License");
you may not use these files except in compliance with the License. You may obtain a copy of
the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software distributed under the
License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
either express or implied. See the License for the specific language governing permissions
and limitations under the License.

Resona Server: this program is free software: you can redistribute it and/or modify it under
the terms of the GNU Affero General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later version. This
program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
Affero General Public License for more details. You should have received a copy of the GNU
Affero General Public License along with this program. If not, see
<https://www.gnu.org/licenses/>.