# libNavigationSDK.so 시간 가중 패치 소스 (TMAP)

설계와 지점별 설명: 상위 프로젝트 `docs/tmap/N2_patch.md`. 버전마다 주소·오프셋이 바뀌므로 파일을 버전별로 둔다.

- `patch_<VER>.s`: 케이브 코드와 각 지점의 분기 스텁(ARM64). `defsyms_<VER>.txt` = 원본 .so 안 함수·지점 주소.
  (11.8.4.4075 → 11.9.1.4179 변경: 모든 지점 주소 이동, SDI 종점 유예 카운터 `this+0x320` → `this+0x328`. 케이브 로직은 동일.)
- `build.py <원본.so> <VER>`: NDK clang/ld.lld로 조립·링크해 `blocks_<VER>.json`(지점별 새 바이트)을 만든다. NDK 경로는 `NDK_LLVM_BIN`으로 바꿀 수 있다.
- `mkjson.py <원본.so> <VER>`: `blocks_<VER>.json`과 ELF 헤더 수정(마지막 RW PT_LOAD memsz, .bss sh_size — ELF에서 자동 계산)을 원본 바이트와 함께 `../navsdk_<VER>.json`으로 낸다.
- `../mktxt.py <VER>`: `navsdk_<VER>.json` → 리소스 `patches/src/main/resources/tmap/navsdk_<VER>.txt`(TmapPatch.kt가 읽음).
- `../patch_navsdk.py IN.so OUT.so --json ../navsdk_<VER>.json`: JSON 목록을 적용한다(원본 sha256과 지점별 원래 바이트 확인). Morphe 패치도 같은 JSON을 쓴다.
