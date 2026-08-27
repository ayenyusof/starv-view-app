# StarV View Control

Приложение-компаньон для умных очков **Meizu StarV View**, сделанное по реверсу
официального MYVU AR (`com.upuphone.star.launcher.intl`, см. `~/starv-view-app`).
Управляет очками по **настоящему USB HID-каналу** через родные библиотеки
`libsv_hid.so` из оригинального APK.

> **Про нативные библиотеки:** `libsv_hid.so` и `libsv_hid_wrapper.so` взяты
> напрямую из оригинального приложения **MYVU AR от Meizu** (arm64, XAPK)
> без каких-либо изменений и включены в репозиторий как есть. Все права на
> них принадлежат Meizu; здесь они используются для совместимости
> с очками StarV View.

**Стек:** Kotlin 2.0 · Jetpack Compose · Material 3 Expressive-стиль
(крупные радиусы, пилюльные кнопки, spring-анимации).

## Что умеет

| Вкладка | Функции |
|---|---|
| **Очки** | статус USB (modelId 1002), переименование очков (карандаш у имени), яркость (`sv_hid_set_both_brightness`), режимы Dim/Movie/Pro (`sv_hid_switch_display_style_mode`), 2D/3D (`sv_hid_set_2D3D_state`), таймаут сна, рецентр, 3DoF/0DoF, кнопка «Об устройстве» с полным паспортом (SN, прошивки, IMU, калибровка) |
| **AR Space** | вход/выход (3DoF-закреплённый экран), выбор DoF-режима с анимированной визуализацией, калибровка взгляда (`sv_hid_send_calibration_data_to_imu`) |
| **Тачпад** | шпаргалка жестов + живая площадка ввода: распознаёт тап/двойной тап/удержание/свайпы, консоль событий |

Из «Очек» открываются: **Настройки** (темы: системная / светлая / тёмная / AMOLED — все
Monet, динамический цвет Android 12+) и **Об устройстве** (вся информация, которую
отдают очки по HID).

## Реальный транспорт (USB HID)

Ключевая часть — воссозданный JNI-слой оригинала:

```
app/src/main/jniLibs/arm64-v8a/
  libsv_hid.so           — HID-протокол очков (из XAPK, без изменений)
  libsv_hid_wrapper.so   — JNI-обёртка (из XAPK, без изменений)

app/src/main/java/com/xjmz/openxr/usb/hid/
  SvHidWrapper.kt        — тот же класс/пакет/сигнатуры, что в MYVU AR:
                           native-регистрация идёт по имени, поэтому
                           оригинальная .so подхватывается как есть
  IEventCallback.kt      — колбэки из native (яркость, ношение, key events…)

app/src/main/java/com/example/starvcompanion/glasses/
  UsbGlassesTransport.kt — connect: requestPermission → openDevice →
                           ParcelFileDescriptor.fromFd(fd) →
                           svHidInit(fd, vid == 13080) → svHidStart() →
                           чтение SN/модели/версий; события → GlassesState
```

VID/PID-фильтр и последовательность подключения скопированы с
`com.xjmz.glasses.usb.hid.HidManager` оригинала: VID `{10821, 13080}`,
PID `{8272, 8273, 1060, 1064, 1074}` (см. `res/xml/starv_device_filter.xml`).

Подключение очков по USB-C даёт системный диалог разрешения — после него
приложение открывает HID-канал автоматически. Достаточно вынуть/вставить
кабель — транспорт сам переподключится (ATTACHED/DETACHED broadcast'ы).

## Архитектура

```
ui/screens/*                    — Compose-экраны (не знают про транспорт)
glasses/GlassesTransport.kt     — интерфейс аппаратного слоя
glasses/UsbGlassesTransport.kt  — очки (libsv_hid.so по USB)
glasses/GlassesViewModel.kt     — AndroidViewModel поверх транспорта
settings/AppSettings.kt         — настройки приложения (тема), SharedPreferences
```

## Сборка

1. Открой папку проекта в Android Studio (Ladybug+).
2. Gradle sync (AGP 8.7.3 / Kotlin 2.0.21 / Compose BOM 2024.12).
3. Run на устройстве API 29+ с подключёнными очками (arm64).

## Заметки

- StarV View питается от телефона по USB-C (собственной батареи нет).
- Если нативная библиотека недоступна (эмулятор x86), транспорт пишет об
  этом в лог событий на главном экране.
- `svHidSetBrightness` ставит уровень сразу обоим глазам — раздельной
  яркости L/R в протоколе очков нет (как и в оригинальном MYVU AR),
  поэтому в UI один слайдер.
- 3DoF/AR Space — это рендер на стороне телефона (системный OpenXR-рантайм
  Meizu/Flyme, `DOFCtrlBinder`), HID-командой не переключается; на
  не-Meizu телефоне недоступен.
- Прошивка/OTA (`svHidSetFirmwareFilepath`, `svHidRestartUpgrade`) объявлены
  в SvHidWrapper, но в UI не подключены — осознанно.
