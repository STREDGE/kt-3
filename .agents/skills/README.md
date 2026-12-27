# Навыки Codex для «Связь: Ион и Спора»

Открой проект `kt-3` в Codex. Опиши задачу своими словами или укажи имя навыка с `$`. При необходимости сочетай навыки.

> Используй `$kt3-levels` и `$kt3-chain-bot`. Проверь, сможет ли Спора на карте «Противовес» пройти ворота с напарником-ботом. Сначала воспроизведи сценарий, покажи, на каком шаге возникает проблема.

| Навык | Когда пригодится |
|---|---|
| [`$kt3-game-design`](kt3-game-design/SKILL.md) | Сценарии для двоих, бота и разных режимов |
| [`$kt3-levels`](kt3-levels/SKILL.md) | Разметка карт, подсказки, флаги и тупики |
| [`$kt3-physics`](kt3-physics/SKILL.md) | Прыжки, столкновения, стихии и поведение ловушек |
| [`$kt3-chain-bot`](kt3-chain-bot/SKILL.md) | Натяжение цепи, подсадка, навигация и помощь бота |
| [`$kt3-controls`](kt3-controls/SKILL.md) | Стик, крестовина, мультитач, раскладка и поворот камеры |
| [`$kt3-ui`](kt3-ui/SKILL.md) | Навигация, кириллица, размеры кнопок и подсказки |
| [`$kt3-progress`](kt3-progress/SKILL.md) | Сохранения, кристаллы, бонусы и открытие глав |
| [`$kt3-render-2d`](kt3-render-2d/SKILL.md) | Тайлы, жидкости, освещение, Canvas и эффекты AGSL |
| [`$kt3-render-3d`](kt3-render-3d/SKILL.md) | Камера, глубина, тени и отрисовка через OpenGL ES |
| [`$kt3-camera`](kt3-camera/SKILL.md) | Скалы, зум, плавность, тряска и общий экран |
| [`$kt3-assets`](kt3-assets/SKILL.md) | Облики, Blender, модели K3M, материалы и карты света |
| [`$kt3-audio`](kt3-audio/SKILL.md) | Синтез, громкость, панорама и кэш звуков Android |
| [`$kt3-netcode`](kt3-netcode/SKILL.md) | Лобби, роли, предсказание и синхронизация состояния |
| [`$kt3-connectivity`](kt3-connectivity/SKILL.md) | Комнаты по Wi-Fi и IP, Tailscale и мост Go |
| [`$kt3-performance`](kt3-performance/SKILL.md) | FPS, нагрев, время загрузки и бюджет геометрии |
| [`$kt3-qa`](kt3-qa/SKILL.md) | Подбор тестов Gradle и проверка результатов прогона |
| [`$kt3-android-release`](kt3-android-release/SKILL.md) | Gradle, NDK, ARM, ресурсы, подпись и обновление |

## Как использовать набор

Навыки хранятся вместе с игрой в `.agents/skills`. Если открытый чат их ещё не показывает, прочитай выбранный `SKILL.md` из этой папки. При создании новой сессии открывай корень игры. Для физики, камеры и оптимизации совмещай профильные инструкции с `$kt3-qa`.

`python3 tools/level.py --map 2 8` показывает карты. Команда `python3 tools/plan.py levels chain-bot` печатает фильтры для Gradle. Все сборки и тесты выполняются в GitHub Actions. Для APK используй `$kt3-android-release`.

## Восстановление ECC при смене среды

Набор игры работает самостоятельно. В этой среде дополнительно установлен нативный плагин [ECC 2.2.3](https://github.com/affaan-m/everything-claude-code/tree/88e768f5966094ce7ee163d205ce61c0a566ae31). В новой среде с Codex CLI, если нужен тот же комплект, зарегистрируй эту ревизию и установи плагин один раз.

```bash
codex plugin marketplace add https://github.com/affaan-m/everything-claude-code.git --ref 88e768f5966094ce7ee163d205ce61c0a566ae31
codex plugin add ecc@ecc
codex plugin list --json
```

Проверь поля `installed` и `enabled` у `ecc@ecc`. Новую сессию открывай после установки. Доверие скрипту запуска ECC настраивается отдельно в Codex. Не публикуй пользовательские настройки, кэш плагина или ключи в репозитории игры.
