# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Capture Tools는 순정 Android 및 삼성의 화면 녹화·스크린샷 기능을 확장하는 실험적인 Vector 모듈입니다.

Android 15(API 35) 이상 · 64비트 ARM(`arm64-v8a`) 전용 · 최신 서명된 릴리스 APK는 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 또는 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)에서 다운로드할 수 있습니다.

## 주요 기능

### 녹화 영역 및 회전

- 녹화 시작 시의 영상 크기를 유지하고 기기 회전에 맞춰 화면을 90도 회전해 검은 여백을 줄입니다.
- 180도 방향 전환 무시 설정을 검은 여백 보정과 독립적으로 전환할 수 있습니다.
- 삼성의 **녹화할 영역**에서 전용 선택 화면을 열어 최근 기록·전체 목록·검색으로 앱이나 창을 선택할 수 있습니다.
- 선택한 메인 창에만 녹화를 고정할 수 있습니다.

### 오디오

- 앱 녹화 시 대상 앱의 오디오만 녹음할지 기기 전체 오디오를 녹음할지 선택할 수 있습니다.
- 순정 Android와 삼성 녹화 모두에서 내부 오디오에 통화 재생음을 포함할 수 있습니다(기본값 꺼짐).
- 미디어와 마이크를 동시에 녹음하거나 스피커 사용 시 마이크를 우선할 수 있으며, 삼성 녹화에서는 녹음 음량도 조절할 수 있습니다.

### 제어 UI 및 스크린샷

- 녹화 제어 바, 카운트다운, 오른쪽에 중복 표시되는 미러링 아이콘을 개별 설정할 수 있습니다.
- 삼성 녹화 표시를 오른쪽으로 옮겨도 탭하여 녹화를 중지할 수 있습니다(세로 모드용, 기본값 꺼짐).
- 녹화 중 회전이나 연속 스크린샷 촬영 시 제어 UI가 찍히는 현상을 줄입니다.
- 스크린샷 및 화면 녹화 제한 해제를 각각 독립적으로 설정할 수 있습니다(기본값 꺼짐).
- 게임 중 스크린샷 툴바를 숨기거나 촬영 직후 자동 분석을 생략할 수 있습니다.
- **저장 후 스크린샷 분석 CPU 10% 제한**(root 권한 필요): 삼성의 저장 후 분석 프로세스를 전체 코어 합산 CPU 시간의 10%로 제한하며, 상시 서브셸 생성 없는 절전 백오프 모니터링으로 부하를 줄입니다.
- 삼성 캡처나 SystemUI의 스크린샷 프로세스를 메모리에 대기시켜 촬영 시 실행 지연을 줄일 수 있습니다(대기 중 RAM 사용량 증가).
- 삼성 캡처 대기 상태를 유지하면서 툴바가 닫힌 뒤 DexKit으로 식별한 정리 루틴으로 불필요한 GPU·그래픽 캐시를 자동 해제할 수 있습니다.
- 삼성 캡처의 **사용자 지정 설정**과 앱 설정이 서로 동기화됩니다.

v0.4.15부터 촬영 UI의 글래스 효과는 [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools)에서 관리하며 기존 설정을 1회 자동 이전합니다.

## 지원 환경

설치에는 Android 15(minSdk 35) 이상의 64비트 ARM(`arm64-v8a`) 기기가 필요하며 타깃은 Android 17(targetSdk 37)입니다. 모듈 사용에는 지원되는 root 환경과 libxposed API 102 지원 Vector가 필요합니다.

- **Android 15·16 Galaxy**: 호환되는 삼성 캡처에서 게임 중 툴바 숨김과 촬영 직후 자동 분석 생략을 지원합니다. Android 16에서는 내부 구조가 일치하면 화면 녹화 기능도 지원합니다.
- **Android 17 / One UI 9 이상 Galaxy**: 기기명·빌드 번호 제한 없이 SystemUI, 삼성 캡처, 시스템 프레임워크의 내부 구조를 기능별로 동적 매칭합니다. 자세한 확인 내역은 [Android 17 호환성 기록(일본어)](compatibility/android17.md)을 참고하세요.

## 설치 및 사용 방법

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 또는 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)에서 서명된 릴리스 APK를 설치합니다.
2. Vector에서 모듈을 활성화하고 Android 시스템, SystemUI, 삼성 캡처를 대상으로 선택합니다(Android 15·16에서 스크린샷 기능만 사용할 경우 삼성 캡처만 선택).
3. 시스템 프레임워크에 처음 로드할 때는 소프트 리부트를 수행합니다.
4. 앱에서 마스터 스위치를 켜고 원하는 기능을 선택합니다. 설정은 다음 녹화·촬영부터 적용됩니다.

삼성 설정 앱의 **유용한 기능 → 화면 캡처 및 화면 녹화 → 사용자 지정 설정**에서도 설정에 접근할 수 있습니다.

### 탭 및 외관

- **공통**(순정/삼성 공용 설정), **Galaxy**(삼성 캡처 전용), **상태**(대상별 로드 상태 및 크래시 보호 해제), **정보**(버전·자동 시작·Material You·라이선스) 탭으로 구성됩니다(스크린샷 전용 모드에서는 공통 탭과 자동 시작 숨김).
- Material 3 라이트/다크 테마와 **Material You** 다이나믹 컬러를 지원하며, **정보 → 오픈소스 라이선스**에서 앱(MIT)과 라이브러리 라이선스를 전체 화면으로 검색·복사할 수 있습니다.

## 지원 언어

앱은 아래 10개 언어를 모두 지원합니다. Android 13 이상에서는 OS 기본 **앱 언어** 설정(설정 → 애플리케이션 → Galaxy Capture Tools → 언어)으로 앱 언어를 별도 지정할 수 있습니다.

- 영어 (`en`)
- 일본어 (`ja`)
- 한국어 (`ko`)
- 중국어 간체 (`zh-CN`)
- 중국어 번체 (`zh-TW`)
- 러시아어 (`ru`)
- 포르투갈어(브라질) (`pt-BR`)
- 인도네시아어 (`id`)
- 튀르키예어 (`tr`)
- 스페인어 (`es`)

## 자동 시작, 첫 잠금 해제 및 업데이트 호환성

- **부팅 시 자동 시작**은 기본 켜짐이며 선택한 기능만 복원합니다.
- 설정과 분석 캐시에 의존하는 훅은 **부팅 후 첫 잠금 해제** 시 시스템 이벤트로 초기화되므로 폴링이나 추가 상주 서비스가 필요 없습니다.
- 대상 앱 업데이트 후에는 Galaxy Capture Tools를 한 번 열어 준비를 마친 뒤 대상 앱을 다시 실행하세요. DexKit 2.3.1로 대상을 동적 식별하고 결과를 앱별로 캐시하며, 유일하게 특정할 수 없는 기능은 안전하게 건너뜁니다.

## 안정성, 경량화 및 제한 사항

- DexKit 탐색·크래시 보호(HostGuard / CrashGuard)·SystemUI 메인 스레드·오디오/녹화 폴백·스크린샷 CPU 제한 모니터링을 최적화했습니다.
- 릴리스 APK는 `arm64-v8a`와 10개 언어만 포함하며 R8 축소, 메타데이터 제외, V2/V3 서명으로 크기와 DEX 메모리 점유를 최소화했습니다.
- 삼성의 **화면 일부** 녹화에는 회전 보정이 적용되지 않으며, 일부 DRM 보호 콘텐츠는 제한 해제 시에도 검은 화면이 될 수 있습니다.
- 통화 오디오 녹음은 실험 기능이며 셀룰러 통화·블루투스·앱 자체 오디오 경로에서는 동작하지 않을 수 있습니다.

## 비활성화 및 크래시 보호

마스터 스위치를 끄면 개별 설정을 유지한 채 모든 확장을 중지합니다. 완전히 비활성화하려면 Vector에서 끄고 대상 프로세스를 재로드하세요. 반복 크래시 시 HostGuard가 해당 프로세스의 훅을 중지하며, 원인 해결 후 **상태 → 크래시 보호 해제**와 소프트 리부트로 복구할 수 있습니다(모듈/대상 앱 버전 변경 시 자동 초기화).

## 개발자 정보 및 라이선스

빌드·설계·검증 방법은 [개발자 가이드(일본어)](development.md)와 [빌드 환경](build-environment.md)을 참고하세요. 문제 제보는 [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues)에 기기명, OS·대상 앱 버전, 재현 절차를 함께 남겨 주세요.

본 앱은 [MIT 라이선스](../LICENSE)로 공개됩니다. 삼성 공식 앱이 아닙니다.

[OneUI Mods 앱 목록](https://github.com/OneUI-Mods)

## 개발 후원하기

이 프로젝트가 도움이 되었다면 [GitHub Sponsors](https://github.com/sponsors/ryuya0124)를 통해 개발을 후원해 주세요.

[![개발 후원하기](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
