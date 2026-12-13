# myfit

Персональный фитнес-трекер и счётчик КБЖУ для Android.

- Целевое устройство: Pixel 11 Pro (Android, Health Connect) + Huawei HarmonyOS 4.3 (API 31, apk-only, без GMS).
- Стек: Kotlin + Jetpack Compose (модули портируются из MyAssist: сканер ШК, OpenAI-совместимый inference, MCP-клиент).
- Справочники продуктов: Open Food Facts (REST) + ВкусВилл (MCP/REST).
- Полное ТЗ: `docs/TZ-MYFIT.md`.

Статус: **ТЗ принято как основа имплементации** — [`docs/TZ-MYFIT.md`](docs/TZ-MYFIT.md) (15 разделов, замороженные решения, дорожная карта M1–M5, file-by-file чек-лист M1). Исследовательская база: [`docs/research/`](docs/research/) (порт-инвентарь MyAssist, MCP РФ, Health Connect/Huawei, Open Food Facts — все проверены живыми запросами 2026-12-13).
