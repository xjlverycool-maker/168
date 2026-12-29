# 多主题规范与设计令牌

本规范约束 Trackr 中**视觉主题、配色来源与设计令牌**的组织方式。实现与审查遵循一条核心原则：**业务组件只读语义令牌，不判断界面模式、不读取配色来源**。

## 1. 三层输入与单一装配点

主题由三个彼此正交的用户偏好决定，统一经 `TrackrTheme()` 装配：

| 输入 | 类型与位置 | 取值 |
| :--- | :--- | :--- |
| 界面模式 | `UiMode`（`core/model/.../UiMode.kt`） | `Standard` / `Elder` |
| 深浅偏好 | `ThemeMode`（`core/model/.../ThemeMode.kt`） | `System` / `Light` / `Dark` |
| 配色方案 | `ThemeColors`（`core/model/.../ThemeColors.kt`） | `System` / `Preset` / `Custom` / `Imported` |

偏好由 `DefaultSettingsRepository` 以 `StateFlow` 暴露，经 DataStore 持久化；`TrackrRoot()` 收集后传入 `TrackrTheme(uiMode, themeMode, themeColors)`。

`TrackrTheme()`（`core/designsystem/.../theme/Theme.kt`）是唯一裁决点：

1. `tokensFor(uiMode)` 选定 `StandardTokens` 或 `ElderTokens`。
2. 标准版且存在 `themeColors` 时，`rememberThemeColorScheme()` 生成 `ColorScheme`；导入方案的 `isDark` 直接决定全应用明暗（系统栏图标、到站状态色随之更新）。
3. 长辈版始终使用 `ElderTokens` 的高对比配色，忽略用户自定义的 `ThemeColors`，但**不修改** DataStore 中已保存的配置。
4. 通过 `CompositionLocalProvider` 下发 `LocalUiMode`、`LocalDarkTheme`、`LocalTrackrColors`、`LocalTrackrDimens`、`LocalTrackrTypography`、`LocalMinimumInteractiveComponentSize`、`LocalBusSemanticColors`、`LocalExtendedColors`，再套用 `MaterialExpressiveTheme(colorScheme, motionScheme, shapes, typography)`。

组件统一通过 `MaterialTheme.colorScheme/typography/shapes` 与 `TrackrTheme.isDark / colors / dimens / uiMode` 读取令牌。

## 2. 配色来源与生成

`ThemeColors` 只保存**选择**，不保存壁纸取色快照，以便系统主题变化时继续跟随：

```text
System   → rememberSystemThemeColors() 读系统主/辅/三色（Android 有效，其余平台回退预设色），followSystem 时直接用系统 ColorScheme
Preset   → ThemeSeed（Blue / Teal / Purple / Rose / Orange / Gray）作种子色
Custom   → 用户自定义 HEX（customRgb，限制 0..0xFFFFFF）
Imported → 导入并保存的 ThemeScheme（按 ThemeRole 逐角色指定 ARGB）
```

- 非系统直用与导入场景，用 `materialkolor` 的 `dynamicColorScheme(seedColor, isDark, style, ColorSpec.SpecVersion.SPEC_2021)` 生成完整 M3 `ColorScheme`。
- `ThemeColorStyle` 支持 9 种：`TonalSpot`、`Neutral`、`Vibrant`、`Expressive`、`Fidelity`、`Content`、`Monochrome`、`Rainbow`、`FruitSalad`。
- `SystemThemeSeed` 可选 `Primary` / `Secondary` / `Tertiary`。
- `ThemeColors.normalized()` 做字段容错：非法 `customRgb` 回退默认蓝；来源为 `Imported` 但当前方案已被删除时退回 `Preset`，避免状态停在「导入来源但无方案」。
- 导入方案按导入先后存于 `schemes`（上限 `ThemeScheme.MAX_SAVED`），`schemeId` 指向当前生效方案；切回其他来源时保留已保存方案。
- 设置界面位于 `:feature:me` 的 `ThemeSettingsScreen` / `ThemeSchemesScreen`，内置若干 `.ashellyoucolorscheme` 资源方案（见 `BuiltInThemes.kt`），支持导入、导出与 JSON 配色编辑器。

## 3. 令牌分层

### 3.1 `ThemeTokens` 接口与两套实现

`ThemeTokens` 规定一种界面模式的完整令牌集合：`colorScheme(darkTheme)`、`colors(darkTheme)`、`typography`、`trackrTypography`、`shapes`、`dimens`、`motion`。

| 实现 | 适用场景 | 关键差异 |
| :--- | :--- | :--- |
| `StandardTokens` | 标准版 | `LightColorScheme` / `DarkColorScheme`、`StandardDimens`、`MotionScheme.expressive()` |
| `ElderTokens` | 长辈版 | 高对比黑字白底 / 白字黑底、正文对比 ≥ 7:1、大字号、64dp 触控、`MotionScheme.standard()`（少弹跳） |

### 3.2 公交语义色 `TrackrColors`

`TrackrColors` 为 M3 `ColorScheme` 之外的业务语义层（`Color.kt`），字段在两套模式间保持同名：

| 字段 | 语义 |
| :--- | :--- |
| `go` / `goContainer` | 已到站、≤ 1 站、≤ 3 分钟 |
| `warn` / `warnContainer` | 末班已过、停运、无数据 |
| `walk` | 已过站、步行段、次要说明 |

`legacyBusColors()` 与 `legacyExtendedColors()` 从 `TrackrColors` 与 `ColorScheme` 派生旧版扩展色，供尚未迁移的组件过渡使用；新增组件应直接读取 `TrackrTheme.colors` 与 `MaterialTheme.colorScheme`。

透明度调整优先使用 `.withValues(alpha: ...)`，例如 `MaterialTheme.colorScheme.primaryContainer.withValues(alpha: 0.3f)`，不散落硬编码色值。

### 3.3 尺寸与触控热区

`TrackrDimens`（`Dimens.kt`）通过 `TrackrTheme.dimens` 读取：

| 字段 | 标准版 | 长辈版 |
| :--- | :--- | :--- |
| `spaceXs / spaceS / spaceM / spaceL / spaceXl` | 4 / 8 / 12 / 16 / 24 dp | 同标准版 |
| `screenPadding` | 12 dp | 16 dp |
| `cardPadding` | 16 dp | 20 dp |
| `minTouchTarget` | 48 dp | 64 dp |

`minTouchTarget` 同时注入 M3 的 `LocalMinimumInteractiveComponentSize`，因此 `FilledButton`、`OutlinedButton`、`IconButton` 等组件点击区随界面模式自动放大。

### 3.4 排版、圆角与动效

- `Typography` / `TrackrTypography`（`Type.kt`）：长辈版在 `ElderTypography` 中统一放大，正文 20sp、最小 18sp；`TrackrTypography.eta` 为 56sp / 60sp，`item` 为 22sp / 28sp。所有字号使用 `sp`，可叠加系统字体缩放。
- `StandardShapes`（`Shape.kt`）：`small = 8dp`（线路号、chip）、`medium = 16dp`（卡片）、`extraLarge = 28dp`（底部弹层）；按钮与胶囊沿用 M3 默认 `CircleShape`。长辈版复用同级圆角，靠触控尺寸变化提升可点性。
- 动效：标准版 `MotionScheme.expressive()`，长辈版 `MotionScheme.standard()`；通用弹簧辅助函数 `expressiveSpringSpec()`、`busChipSpringSpec()`、`expressiveRotateSpringSpec()` 定义在 `Theme.kt`。

## 4. 扩展约束

1. **业务页面零模式分支**：`:feature:*`、`:core:ui` 与 `:composeApp` 的业务组件严禁按 `UiMode` 或配色来源做 `if/else` 换肤；只消费语义令牌。模式切换只在 `TrackrTheme()` 与 `tokensFor()` 生效。
2. **长辈版不污染用户配置**：进入长辈版仅改变解析结果，不写入 DataStore；退出后原有主题、配色与导入方案原样恢复。
3. **扩展令牌走 `ThemeTokens`**：新增模式时实现该接口并在 `tokensFor()` 登记，保持语义字段名不变。
4. **无障碍底线**：公交语义色彼此可辨；深浅色与反色卡满足 WCAG ≥ 4.5:1（长辈版正文对背景 ≥ 7:1）；保留完整语义描述与最小触控热区。
5. **跨平台一致**：`commonMain` 仅系统取色通过 `expect/actual`（`rememberSystemThemeColors()`）分平台实现，其余令牌与主题组件全部共享。

## 5. 验证清单

```bash
./gradlew :core:designsystem:testandroidHostTest
./gradlew :feature:me:testandroidHostTest
./gradlew :core:designsystem:compileKotlinIosSimulatorArm64
./gradlew test
```

主题相关契约测试集中在 `core/designsystem/src/androidHostTest/.../ThemeColorSchemeTest.kt`、`TrackrThemeTest.kt` 与 `feature/me/src/androidHostTest/.../ThemeSettingsScreenTest.kt`；涵盖深浅色方案生成、长辈版高对比与触控尺寸、主题设置交互及导入方案容错。
