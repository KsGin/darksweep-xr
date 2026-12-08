# 暗网清道夫 XR (DarkSweep XR)

赛博朋克黑色电影风格的第一人称 VR 案发现场善后与潜行清理游戏，基于 **PICO Spatial SDK (Android/Kotlin + Spatial ECS + SpatialUI)** 原生打造，面向 PICO OS 6 设备稳跑 90 FPS。

## 核心玩法
- **4 大风格迥异的高精烘焙关卡**：404 断联霓虹公寓、7 号港口冷库、天际丝绒会所（68F）、午夜地铁 9 号线。
- **4 种物理交互清理工具**：生物泡沫枪（溶解顽固凝血）、高压水枪（冲散厚血泊）、脉冲吸污仪（负压吸干 + 紫外烘干）、反重力拾取器（远距收取证物/垃圾并物理牵引裹尸袋与家具归位）。
- **赛博义眼扫描 & 监控终端黑入**：左手 `X` 键触发义眼脉冲定位残余证物与血迹；黑入安保终端干扰 NCPD 警讯延迟倒计时并冲刺 S 级评价。
- **全 3D 开门撤离 & 警用无人机 CCTV 验收**：按下玄关 `EXIT` 开关触发第一人称开门、装备分批飞离与步出撤离演出，随后切入高角 CCTV 视角实时观看警用无人机扫描现场并出具 NCPD 勘查报告。
- **义体工坊 & 随机急单**：用黑市信用点解锁永久义体改装，并支持高倍率随机暗网急单挑战。

## 构建说明
需要 JDK 17 与 Android SDK (API 35)：
```bash
./gradlew assembleRelease testReleaseUnitTest
```
生成的 APK 位于 `app/build/outputs/apk/release/app-release.apk`。
