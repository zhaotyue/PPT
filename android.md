# 极简原生 Android 打包模板底稿

这是已经跑通并验证通过的极简原生 `Activity` 打包底稿（不使用 `AppCompat`、`Material`、`ConstraintLayout`，保持包体精简、R8 瘦身、支持通过 GitHub Actions 动态传入应用名/包名/构建类型/CPU 架构/图标路径，目标设备为现代手机与斐讯 N1）。

新开对话做新功能时，请直接基于本底稿修改，只输出需要改动的文件完整代码，注意 YAML 和代码缩进格式，不要重新引入冗余依赖。

## 已定型优化与注意事项

* **最新编译通过记录**：当前工作流与构建链路已成功编译通过；图标自动查找在 `-maxdepth 8` 剪枝 `.git`、`.gradle`、`build`、`mipmap-*`、`drawable*` 与隐藏路径 `./.*` 的基础上，新增目录优先级排序（优先选择 `./app/src/` 下的候选图标，再按字典序择优），支持连字符命名（如 `app-icon.png`）并仅针对文件名过滤 `foreground` / `round` / `monochrome` / `background` / `playstore` / `adaptive` / `small` / `large` 等图层（避免父目录名误伤），若未命中且未传 `icon_path` 则报错退出并提示清晰搜索规则，支持 `png` / `jpg` / `jpeg` / `webp`；校验源路径落在当前仓库根目录内，复制前校验源与目标绝对路径避免先删后拷导致源图标丢失。

* **工作流缩进与输入保留**：完整保留 `app_name`、`package_name`、`build_type`、`abi`、`icon_path` 五个输入参数，检查 `settings.gradle.kts`、`build.gradle.kts`、`app/build.gradle.kts` 是否齐备，若缺少 `./gradlew` 且存在 `gradle` 命令则按 `9.9.2` 兜底生成 wrapper（建议仓库内始终保留完整 `gradlew` 与 `gradle/wrapper/` 以防无预装 `gradle` 命令的 Runner 环境）；包名校验至少两级、按常规小写包段约束并检查常规关键字及常见上下文/软关键字（如 `data`、`sealed`、`annotation`、`companion`、`inner`、`enum`、`suspend`、`value`、`internal`、`lateinit`、`vararg`、`crossinline`、`noinline`、`reified`、`out`）与非法包段，并确保 YAML 缩进与内嵌脚本块层级严格对齐。

* **多类包名、子包与 `import` 同步**：根据 `package_name` 自动移动/生成 `MainActivity.kt` 所在目录并输出按最新修改时间（`mtime`）选源的日志，基于原有 `package` 声明与新旧包名关系推导子包层级并保留目录结构（跨分支包名变更时子包文件会拍平归入目标目录并同步更新声明与导入，同名目标覆盖时会打印来源预警，不同文件在同一目标包出现顶层声明重名时也会打印告警）；通过隔离双引号/三引号字符串与 `//`、`/* ... */` 注释的行扫描识别有效 `package` 声明并在缺失时在文件头注释块后正确插入；对发生迁移的旧包名按主干目标优先、频次与字典序选定主干目标生成映射、打印多目标分流提示与映射表，纳入全量旧包 `R` 引用同步（含反引号标识符、`as` 别名后缀、子包 `.R` 引用以及带前缀边界校验与 `${...}` 模板插值花括号深度跟踪的非字符串/非注释区域行内 `*.R.<类别>` 与 `*.R::class` 引用，子包优先按映射包名对齐，跨分支或根包落回 `{new_pkg}.R`），更新 `import` 时严格执行精确包名或 `old_p + "."` 前缀匹配，同时清理多余旧文件与空目录、保留头部注释并统一换行符。

* **布局、资源与产物命名处理**：`activity_main.xml` 仅在不存在时生成（确保命名空间 `xmlns:android` 为标准纯 URI 字符串）；若 `strings.xml` 中存在重复的 `app_name` 条目则执行最小化正则移除以避免与 `resValue` 冲突（区分独占整行删除与行内元素删除，不整文件重排缩进或冲掉其他节点的注释与声明），移除后若 `<resources>` 为空则规范写出空 `<resources>` 标签并保留原 `<resources>` 属性；写入新图标前先清理旧的 `ic_app_icon.*`；双端统一归一 `ABI_MODE`（非法/未知值回退 `arm64-v8a`）与 `BUILD_TYPE_VAL`（非 `debug` 归一为 `release` 并打印提示），APK 产物收集前先清理历史 `artifacts-out` 目录，显式保留架构标识（若检测到多份产物但文件名不含具体 ABI 标签则打印冲突告警），保留中文及常规可读字符并过滤非法路径符号与多余连续下划线。

* **瘦身与编译配置**：`release` 开启 `isMinifyEnabled = true` 与 `isShrinkResources = true`，无独立签名配置时直接在回退分支输出具体缺失文件说明（`release-keystore.jks` / `keystore.properties`）并安全查找/创建回退至 `debug` 签名（`findByName("debug") ?: maybeCreate("debug")`，并检查 `storeFile` 是否存在，明确标注非正式发布签名，发布前请配置正式签名；设备安装时若之前装过不同签名同包名应用需先卸载旧包）；收窄 `META-INF` 排除范围并补齐 `app/proguard-rules.pro`（后续若引入含反射/协程/序列化依赖，需留意 `kotlin/**` 与 `*.kotlin_metadata` 排除规则，并留意 JDK/JvmTarget 17 兼容及多 Activity 时的 `android:exported` 声明）；去掉默认 `--rerun-tasks` 以保留缓存加速；`app_name` 由 `resValue` 统一生成并做控制字符清洗、多空格合并与空值兜底（不手动做 XML 实体转义以避免 `resValue` 双重转义，含特殊符号应用名建议构建后抽查 `values.xml` 与安装后桌面显示效果）。

## 1. `.github/workflows/build-apk.yml`

```yaml
name: Build Slim APK

on:
  workflow_dispatch:
    inputs:
      app_name:
        description: "应用显示名称（例如：随手记）"
        required: true
        default: "SlimApp"
        type: string
      package_name:
        description: "应用包名（例如：com.yourname.slimapp）"
        required: true
        default: "com.example.slimapp"
        type: string
      build_type:
        description: "构建类型：release（体积小已压缩）或 debug（未压缩）"
        required: true
        default: "release"
        type: choice
        options:
          - release
          - debug
      abi:
        description: "CPU 架构：arm64-v8a（默认，64位主流手机/N1，32位固件可切 armeabi-v7a 或 both）"
        required: true
        default: "arm64-v8a"
        type: choice
        options:
          - arm64-v8a
          - armeabi-v7a
          - both
      icon_path:
        description: "图标路径（可留空，自动查找仓库中的启动图标文件）"
        required: false
        default: ""
        type: string

jobs:
  build:
    runs-on: ubuntu-latest

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Verify root Gradle files and layout
        shell: bash
        run: |
          for req in "settings.gradle.kts" "build.gradle.kts" "app/build.gradle.kts"; do
            if [ ! -f "$req" ]; then
              echo "错误：缺少根级或模块级构建文件 $req"
              exit 1
            fi
          done

          python3 - << 'PYEOF'
          import os
          import re

          layout_file = "app/src/main/res/layout/activity_main.xml"
          if not os.path.exists(layout_file):
              os.makedirs(os.path.dirname(layout_file), exist_ok=True)
              xml_content = """<?xml version="1.0" encoding="utf-8"?>
          <FrameLayout
              xmlns:android="http://schemas.android.com/apk/res/android"
              android:layout_width="match_parent"
              android:layout_height="match_parent">

              <TextView
                  android:id="@+id/tvTitle"
                  android:layout_width="wrap_content"
                  android:layout_height="wrap_content"
                  android:layout_gravity="center"
                  android:textSize="22sp" />

          </FrameLayout>
          """
              with open(layout_file, "w", encoding="utf-8", newline="\n") as f:
                  f.write(xml_content.strip() + "\n")

          strings_file = "app/src/main/res/values/strings.xml"
          if os.path.isfile(strings_file):
              with open(strings_file, "r", encoding="utf-8") as f:
                  s_content = f.read()
              elem_pat = re.compile(
                  r'<string\b[^>]*\bname\s*=\s*["\']app_name["\'][^>]*>.*?</string>',
                  flags=re.DOTALL,
              )
              parts = []
              last = 0
              for m in elem_pat.finditer(s_content):
                  start, end = m.start(), m.end()
                  line_start = s_content.rfind("\n", 0, start) + 1
                  line_end_nl = s_content.find("\n", end)
                  line_end = len(s_content) if line_end_nl == -1 else line_end_nl
                  prefix = s_content[line_start:start]
                  suffix_no_nl = s_content[end:line_end].rstrip("\r")
                  if re.fullmatch(r"[ \t]*", prefix) and re.fullmatch(r"[ \t]*", suffix_no_nl):
                      seg_start = line_start
                      seg_end = line_end + 1 if line_end_nl != -1 else line_end
                      if seg_start >= last:
                          parts.append(s_content[last:seg_start])
                          last = seg_end
                  else:
                      if start >= last:
                          parts.append(s_content[last:start])
                          last = end
              parts.append(s_content[last:])
              cleaned_s = "".join(parts)

              if cleaned_s != s_content:
                  inner_check = re.sub(
                      r"<\?xml[^?]*\?>|<resources\b[^>]*>|</resources>|\s+",
                      "",
                      cleaned_s,
                  )
                  if inner_check == "":
                      res_open = re.search(r"<resources\b([^>]*)>", s_content)
                      attrs = res_open.group(1) if res_open else ""
                      out_xml = f'<?xml version="1.0" encoding="utf-8"?>\n<resources{attrs}>\n</resources>\n'
                  else:
                      out_xml = cleaned_s
                  with open(strings_file, "w", encoding="utf-8", newline="\n") as f:
                      f.write(out_xml)
          PYEOF

      - name: Resolve and apply icon
        shell: bash
        run: |
          ICON_SRC="${{ github.event.inputs.icon_path }}"

          if [ -z "$ICON_SRC" ]; then
            CANDIDATES=$(find . -maxdepth 8 \
              \( -name ".git" -o -name ".gradle" -o -name "build" -o -name "mipmap-*" -o -name "drawable*" -o -path "./.*" \) -prune \
              -o -type f \( \
                -iname "*.png" -o -iname "*.jpg" -o -iname "*.jpeg" -o -iname "*.webp" \
              \) -print | sort)

            ICON_SRC=$(printf '%s\n' "$CANDIDATES" | awk -F/ '
              {
                base = $NF
                low = tolower(base)
                if (low ~ /^(ic[-_]launcher|ic[-_]app[-_]icon|app[-_]icon)([_-][a-z0-9]+)?\.(png|jpg|jpeg|webp)$/ &&
                    low !~ /(^|[_-])(foreground|round|monochrome|background|playstore|adaptive|small|large)([_-]|\.)/) {
                  prio = ($0 ~ /^\.\/app\/src\//) ? 0 : 1
                  printf "%d\t%s\n", prio, $0
                }
              }
            ' | sort -k1,1n -k2,2 | head -n 1 | cut -f2- || true)
          fi

          if [ -z "$ICON_SRC" ] || [ ! -f "$ICON_SRC" ]; then
            echo "错误：未找到可用启动图标文件。自动查找仅匹配文件名以 ic_launcher / ic_app_icon / app_icon 开头的图片（排除 foreground/round/monochrome/background/playstore/adaptive/small/large 图层）；若使用其他文件名或更深目录，请在 icon_path 中填写仓库内相对路径。"
            exit 1
          fi

          REPO_ROOT=$(pwd -P)
          ABS_SRC=$(realpath -e "$ICON_SRC")
          case "$ABS_SRC" in
            "$REPO_ROOT"/*) ;;
            *)
              echo "错误：图标路径必须位于当前仓库目录内: $ICON_SRC"
              exit 1
              ;;
          esac

          EXT="${ICON_SRC##*.}"
          EXT=$(printf '%s' "$EXT" | tr '[:upper:]' '[:lower:]')
          case "$EXT" in
            jpg|jpeg) OUT_NAME="ic_app_icon.jpg" ;;
            webp) OUT_NAME="ic_app_icon.webp" ;;
            png) OUT_NAME="ic_app_icon.png" ;;
            *)
              echo "错误：不支持的图标后缀 .$EXT"
              exit 1
              ;;
          esac

          echo "已选定图标: $ICON_SRC -> $OUT_NAME"
          for dir in mipmap-mdpi mipmap-hdpi mipmap-xhdpi mipmap-xxhdpi mipmap-xxxhdpi; do
            TARGET="app/src/main/res/$dir"
            mkdir -p "$TARGET"
            DST_FILE="$TARGET/$OUT_NAME"
            ABS_DST=$(realpath -m "$DST_FILE")
            if [ "$ABS_SRC" = "$ABS_DST" ]; then
              continue
            fi
            rm -f "$TARGET"/ic_app_icon.*
            cp "$ICON_SRC" "$DST_FILE"
          done

      - name: Sync Kotlin sources package and path
        shell: bash
        env:
          INPUT_PKG_NAME: ${{ github.event.inputs.package_name }}
        run: |
          PKG_NAME_VAL="${INPUT_PKG_NAME:-com.example.slimapp}"
          python3 - "$PKG_NAME_VAL" << 'PYEOF'
          import re
          import sys

          pkg = sys.argv[1].strip()
          forbidden_segments = {
              "in", "is", "fun", "object", "class", "interface", "val", "var",
              "when", "typealias", "as", "break", "continue", "do", "else",
              "false", "for", "if", "null", "return", "super", "this", "throw",
              "true", "try", "while",
              "data", "sealed", "annotation", "companion", "inner", "enum",
              "suspend", "value", "internal", "lateinit", "vararg",
              "crossinline", "noinline", "reified", "out"
          }
          parts = pkg.split(".")
          if len(parts) < 2:
              print(f"错误：包名格式不合法 ({pkg})，至少需要两级包名（如 com.example.app）", file=sys.stderr)
              sys.exit(1)
          for seg in parts:
              if not re.match(r"^[a-z_][a-z0-9_]*$", seg):
                  print(f"错误：包名段不合法 ({seg})，常规包名段请使用小写字母、数字或下划线", file=sys.stderr)
                  sys.exit(1)
              if seg in forbidden_segments:
                  print(f"错误：包名段包含关键字 ({seg})，会导致 Kotlin 编译或可读性问题", file=sys.stderr)
                  sys.exit(1)
          PYEOF

          JAVA_ROOT="app/src/main/java"
          TARGET_DIR="$JAVA_ROOT/${PKG_NAME_VAL//.//}"
          mkdir -p "$TARGET_DIR"

          python3 - "$JAVA_ROOT" "$TARGET_DIR" "$PKG_NAME_VAL" << 'PYEOF'
          import os
          import re
          import sys

          java_root, target_dir, new_pkg = sys.argv[1], sys.argv[2], sys.argv[3]
          ident_pat = r"(?:`[^`]+`|[A-Za-z_][A-Za-z0-9_]*)"
          import_target_pat = rf"(?:{ident_pat}|\*)(?:\.(?:{ident_pat}|\*))*"
          top_decl_re = re.compile(
              rf"^(?:(?:public|internal|private|protected|open|final|abstract|sealed|data|inner|enum|annotation|value|suspend)\s+)*(?:class|object|interface|fun|val|var)\s+({ident_pat})\b"
          )
          r_suffix_lookahead = r"(?:\.[A-Za-z_][A-Za-z0-9_]*|::class(?![A-Za-z0-9_]))"

          def read_normalized(path):
              with open(path, "r", encoding="utf-8") as f:
                  return f.read().replace("\r\n", "\n").replace("\r", "\n")

          def scan_lines_outside_comments_and_strings(lines):
              in_block = False
              in_triple_quote = False
              result = []
              for idx, line in enumerate(lines):
                  s = line.lstrip()
                  pos = 0
                  active_chars = []
                  in_single_quote = False
                  while pos < len(line):
                      if in_triple_quote:
                          if line[pos:pos+3] == '"""':
                              in_triple_quote = False
                              pos += 3
                              continue
                          pos += 1
                          continue
                      if in_block:
                          if line[pos:pos+2] == "*/":
                              in_block = False
                              pos += 2
                              continue
                          pos += 1
                          continue
                      if in_single_quote:
                          if line[pos] == "\\" and pos + 1 < len(line):
                              pos += 2
                              continue
                          if line[pos] == '"':
                              in_single_quote = False
                          pos += 1
                          continue

                      if line[pos:pos+3] == '"""':
                          in_triple_quote = True
                          pos += 3
                          continue
                      if line[pos:pos+2] == "/*":
                          in_block = True
                          pos += 2
                          continue
                      if line[pos:pos+2] == "//":
                          break
                      if line[pos] == '"':
                          in_single_quote = True
                          pos += 1
                          continue
                      active_chars.append(line[pos])
                      pos += 1

                  result.append((idx, "".join(active_chars), s, in_block or in_triple_quote))
              return result

          def extract_old_package(content):
              lines = content.split("\n")
              for _, active, _, _ in scan_lines_outside_comments_and_strings(lines):
                  m = re.match(rf"^\s*package\s+({ident_pat}(?:\.{ident_pat})*)\s*;?\s*$", active)
                  if m:
                      return m.group(1).strip()
              return ""

          def extract_top_level_symbols(content):
              symbols = []
              lines = content.split("\n")
              brace_depth = 0
              for _, active, _, _ in scan_lines_outside_comments_and_strings(lines):
                  stripped = active.strip()
                  if not stripped:
                      continue
                  if brace_depth == 0:
                      m = top_decl_re.match(stripped)
                      if m:
                          symbols.append(m.group(1).strip("`"))
                  for ch in active:
                      if ch == "{":
                          brace_depth += 1
                      elif ch == "}":
                          brace_depth = max(0, brace_depth - 1)
              return symbols

          def derive_sub_parts(old_pkg):
              if not old_pkg or old_pkg == new_pkg:
                  return []
              old_parts = [p.strip("`") for p in old_pkg.split(".") if p]
              new_parts = [p.strip("`") for p in new_pkg.split(".") if p]
              common = 0
              while common < len(old_parts) and common < len(new_parts) and old_parts[common] == new_parts[common]:
                  common += 1
              if len(old_parts) > len(new_parts) and common == len(new_parts):
                  return [p for p in old_parts[len(new_parts):] if re.match(r"^[a-z_][a-z0-9_]*$", p)]
              return []

          def build_pkg_name(sub_parts):
              if sub_parts:
                  return f"{new_pkg}." + ".".join(sub_parts)
              return new_pkg

          def rewrite_inline_r_refs(line, pkg_map, root_old_pkgs):
              if not pkg_map and not root_old_pkgs:
                  return line
              out = []
              pos = 0
              in_single = False
              in_triple = False
              tpl_brace_stack = []
              while pos < len(line):
                  if in_triple:
                      if line[pos:pos+3] == '"""':
                          out.append('"""')
                          in_triple = False
                          pos += 3
                          continue
                      if line[pos:pos+2] == "${":
                          out.append("${")
                          tpl_brace_stack.append(1)
                          pos += 2
                          continue
                      out.append(line[pos])
                      pos += 1
                      continue
                  if in_single:
                      if line[pos] == "\\" and pos + 1 < len(line):
                          out.append(line[pos:pos+2])
                          pos += 2
                          continue
                      if line[pos] == '"':
                          out.append('"')
                          in_single = False
                          pos += 1
                          continue
                      if line[pos:pos+2] == "${":
                          out.append("${")
                          tpl_brace_stack.append(1)
                          pos += 2
                          continue
                      out.append(line[pos])
                      pos += 1
                      continue

                  if tpl_brace_stack:
                      if line[pos] == "{":
                          tpl_brace_stack[-1] += 1
                      elif line[pos] == "}":
                          tpl_brace_stack[-1] -= 1
                          if tpl_brace_stack[-1] == 0:
                              tpl_brace_stack.pop()
                              out.append("}")
                              pos += 1
                              continue

                  if line[pos:pos+3] == '"""':
                      out.append('"""')
                      in_triple = True
                      pos += 3
                      continue
                  if line[pos] == '"':
                      out.append('"')
                      in_single = True
                      pos += 1
                      continue
                  if line[pos:pos+2] == "//" and not tpl_brace_stack:
                      out.append(line[pos:])
                      break

                  matched_ref = False
                  for old_p, mapped_p in sorted(pkg_map.items(), key=lambda kv: len(kv[0]), reverse=True):
                      r_pat = r"(?<![A-Za-z0-9_$.])" + re.escape(old_p) + r"\.R(?=" + r_suffix_lookahead + r")"
                      m = re.match(r_pat, line[pos:])
                      if m:
                          out.append(f"{mapped_p}.R")
                          pos += m.end()
                          matched_ref = True
                          break
                  if not matched_ref:
                      for old_root in sorted(root_old_pkgs, key=len, reverse=True):
                          prefix_pat = (
                              r"(?<![A-Za-z0-9_$.])"
                              + re.escape(old_root)
                              + r"(?:\.[A-Za-z_][A-Za-z0-9_]*)*\.R(?="
                              + r_suffix_lookahead
                              + r")"
                          )
                          m = re.match(prefix_pat, line[pos:])
                          if m:
                              out.append(f"{new_pkg}.R")
                              pos += m.end()
                              matched_ref = True
                              break
                  if not matched_ref:
                      out.append(line[pos])
                      pos += 1
              return "".join(out)

          def rewrite_content(content, pkg_name, pkg_map, root_old_pkgs):
              pkg_line = f"package {pkg_name}"
              lines = content.split("\n")
              scanned = scan_lines_outside_comments_and_strings(lines)
              replaced = False
              for idx, active, _, _ in scanned:
                  if re.match(rf"^\s*package\s+{ident_pat}(?:\.{ident_pat})*\s*;?\s*$", active):
                      lines[idx] = pkg_line
                      replaced = True
                      break
              if not replaced:
                  insert_idx = 0
                  for idx, active, s, was_in_block in scanned:
                      if was_in_block or s == "" or s.startswith("//") or active.strip() == "":
                          insert_idx = idx + 1
                      else:
                          break
                  lines.insert(insert_idx, "")
                  lines.insert(insert_idx + 1, pkg_line)

              sorted_old = sorted(pkg_map.items(), key=lambda kv: len(kv[0]), reverse=True)
              sorted_roots = sorted(root_old_pkgs, key=len, reverse=True)
              import_line_re = re.compile(rf"^(\s*import\s+)({import_target_pat})(\s*(?:as\s+{ident_pat})?\s*;?\s*(?://.*)?)$")
              for idx, line in enumerate(lines):
                  m = import_line_re.match(line)
                  if m:
                      prefix, imp_target, suffix = m.group(1), m.group(2), m.group(3)
                      matched = False
                      for old_p, new_p in sorted_old:
                          if old_p == new_p:
                              continue
                          if imp_target == old_p:
                              lines[idx] = f"{prefix}{new_p}{suffix}"
                              matched = True
                              break
                          if imp_target.startswith(old_p + "."):
                              lines[idx] = f"{prefix}{new_p}{imp_target[len(old_p):]}{suffix}"
                              matched = True
                              break
                      if not matched:
                          for old_root in sorted_roots:
                              if imp_target == f"{old_root}.R" or (
                                  imp_target.startswith(old_root + ".") and imp_target.endswith(".R")
                              ):
                                  lines[idx] = f"{prefix}{new_pkg}.R{suffix}"
                                  break
                  else:
                      lines[idx] = rewrite_inline_r_refs(line, pkg_map, root_old_pkgs)

              return "\n".join(lines).rstrip("\n") + "\n"

          kt_files = []
          if os.path.isdir(java_root):
              for dirpath, _, filenames in os.walk(java_root):
                  for fn in filenames:
                      if fn.endswith(".kt"):
                          full_p = os.path.join(dirpath, fn)
                          kt_files.append((os.path.getmtime(full_p), full_p))

          main_candidates = [item for item in kt_files if os.path.basename(item[1]) == "MainActivity.kt"]
          target_main = os.path.join(target_dir, "MainActivity.kt")

          if main_candidates:
              main_candidates.sort(key=lambda x: (x[0], 1 if os.path.abspath(x[1]) == os.path.abspath(target_main) else 0), reverse=True)
              chosen_main_src = main_candidates[0][1]
              print(f"MainActivity 选源：按最新修改时间选定 {chosen_main_src}")
          else:
              chosen_main_src = None
              print(f"MainActivity 选源：未发现现有 MainActivity.kt，将在 {target_main} 生成默认模板")

          planned_items = []
          old_to_new_counts = {}
          root_old_pkgs = set()

          if chosen_main_src:
              main_raw = read_normalized(chosen_main_src)
              old_main_pkg = extract_old_package(main_raw)
              if old_main_pkg and old_main_pkg != new_pkg:
                  root_old_pkgs.add(old_main_pkg)
              planned_items.append((chosen_main_src, target_main, old_main_pkg, new_pkg, main_raw))
          else:
              default_main = f"""package {new_pkg}

          import android.app.Activity
          import android.os.Bundle
          import android.widget.TextView

          class MainActivity : Activity() {{
              override fun onCreate(savedInstanceState: Bundle?) {{
                  super.onCreate(savedInstanceState)
                  setContentView(R.layout.activity_main)

                  val titleView = findViewById<TextView>(R.id.tvTitle)
                  titleView.text = getString(R.string.app_name)
              }}
          }}
          """.strip() + "\n"
              planned_items.append((None, target_main, "", new_pkg, default_main))

          for _, old_kt in kt_files:
              if os.path.basename(old_kt) == "MainActivity.kt":
                  continue
              raw = read_normalized(old_kt)
              old_p = extract_old_package(raw)
              sub_parts = derive_sub_parts(old_p)
              dst_dir = os.path.join(target_dir, *sub_parts) if sub_parts else target_dir
              dst_other = os.path.join(dst_dir, os.path.basename(old_kt))
              sub_pkg = build_pkg_name(sub_parts)
              planned_items.append((old_kt, dst_other, old_p, sub_pkg, raw))

          for _, _, old_p, final_p, _ in planned_items:
              if old_p and old_p != final_p:
                  root_old_pkgs.add(old_p)
                  freq = old_to_new_counts.setdefault(old_p, {})
                  freq[final_p] = freq.get(final_p, 0) + 1

          pkg_map = {}
          for old_p, freq in old_to_new_counts.items():
              if len(freq) > 1:
                  print(f"提示：旧包 {old_p} 存在多目标分流 {freq}，按主干/高频优先选取主映射")
              pkg_map[old_p] = sorted(
                  freq.items(),
                  key=lambda item: (1 if item[0] == new_pkg else 0, item[1], item[0]),
                  reverse=True,
              )[0][0]
          if pkg_map:
              print("包名映射表：", pkg_map)

          symbol_owners = {}
          for src, dst, _, final_pkg, raw in planned_items:
              for sym in extract_top_level_symbols(raw):
                  key = (final_pkg, sym)
                  prev_file = symbol_owners.get(key)
                  cur_label = src or "<default_template>"
                  if prev_file and prev_file != cur_label:
                      print(f"警告：包 {final_pkg} 下顶层声明 '{sym}' 在多处出现（先前：{prev_file}，当前：{cur_label}）")
                  symbol_owners[key] = cur_label

          seen_dst = {}
          for src, dst, _, _, _ in planned_items:
              abs_dst = os.path.abspath(dst)
              if abs_dst in seen_dst:
                  print(f"提示：目标路径 {dst} 出现同名文件覆盖（先前来源：{seen_dst[abs_dst]}，当前来源：{src}）")
              seen_dst[abs_dst] = src or "<default_template>"

          keep_targets = set(seen_dst.keys())

          for _, dst, _, final_pkg, raw in planned_items:
              os.makedirs(os.path.dirname(dst), exist_ok=True)
              updated = rewrite_content(raw, final_pkg, pkg_map, root_old_pkgs)
              with open(dst, "w", encoding="utf-8", newline="\n") as f:
                  f.write(updated)

          for _, old_kt in kt_files:
              if os.path.abspath(old_kt) not in keep_targets and os.path.exists(old_kt):
                  os.remove(old_kt)

          if os.path.isdir(java_root):
              for dirpath, _, _ in os.walk(java_root, topdown=False):
                  if dirpath == java_root:
                      continue
                  if not os.listdir(dirpath):
                      os.rmdir(dirpath)
          PYEOF

      - name: Build and collect APKs
        shell: bash
        env:
          INPUT_APP_NAME: ${{ github.event.inputs.app_name }}
          INPUT_PKG_NAME: ${{ github.event.inputs.package_name }}
          INPUT_BUILD_TYPE: ${{ github.event.inputs.build_type }}
          INPUT_ABI: ${{ github.event.inputs.abi }}
        run: |
          APP_NAME_VAL="${INPUT_APP_NAME:-SlimApp}"
          PKG_NAME_VAL="${INPUT_PKG_NAME:-com.example.slimapp}"
          RAW_BUILD_TYPE=$(printf '%s' "${INPUT_BUILD_TYPE:-release}" | tr '[:upper:]' '[:lower:]' | xargs)
          if [ "$RAW_BUILD_TYPE" = "debug" ]; then
            BUILD_TYPE_VAL="debug"
          else
            if [ -n "$RAW_BUILD_TYPE" ] && [ "$RAW_BUILD_TYPE" != "release" ]; then
              echo "提示：未知 build_type ($RAW_BUILD_TYPE)，已归一化为 release"
            fi
            BUILD_TYPE_VAL="release"
          fi

          RAW_ABI=$(printf '%s' "${INPUT_ABI:-arm64-v8a}" | tr '[:upper:]' '[:lower:]' | xargs)
          case "$RAW_ABI" in
            both|armeabi-v7a|arm64-v8a) ABI_VAL="$RAW_ABI" ;;
            *) ABI_VAL="arm64-v8a" ;;
          esac

          if [ "$BUILD_TYPE_VAL" = "debug" ]; then
            TASK="assembleDebug"
            OUT_DIR="app/build/outputs/apk/debug"
          else
            TASK="assembleRelease"
            OUT_DIR="app/build/outputs/apk/release"
          fi

          if [ ! -f "./gradlew" ]; then
            if command -v gradle >/dev/null 2>&1; then
              gradle wrapper --gradle-version 9.9.2 --distribution-type bin
            else
              echo "错误：未检测到 ./gradlew 且环境中无 gradle 命令，请确保仓库包含完整的 gradlew 与 gradle/wrapper 配置"
              exit 1
            fi
          fi
          chmod +x ./gradlew

          ./gradlew "$TASK" \
            -PAPP_NAME="$APP_NAME_VAL" \
            -PAPP_ID="$PKG_NAME_VAL" \
            -PABI_MODE="$ABI_VAL" \
            --no-daemon

          rm -rf artifacts-out
          mkdir -p artifacts-out
          python3 - "$APP_NAME_VAL" "$BUILD_TYPE_VAL" "$ABI_VAL" "$OUT_DIR" << 'PYEOF'
          import glob
          import os
          import re
          import shutil
          import sys

          app_name, build_type, abi_mode, out_dir = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
          safe_name = re.sub(r'[\\/:*?"<>|\x00-\x1f]+', "_", app_name.strip())
          safe_name = re.sub(r"\s+", "_", safe_name)
          safe_name = re.sub(r"_+", "_", safe_name).strip("_") or "SlimApp"

          apks = sorted(glob.glob(os.path.join(out_dir, "*.apk")))
          for apk in apks:
              base = os.path.basename(apk)
              abi_tag = ""
              for candidate_abi in ("arm64-v8a", "armeabi-v7a"):
                  if candidate_abi in base:
                      abi_tag = candidate_abi
                      break
              if not abi_tag:
                  abi_tag = abi_mode
                  if len(apks) > 1:
                      print(f"警告：检测到多份 APK 但文件名未包含具体 ABI 标签，回退使用 {abi_mode} 可能导致命名冲突（当前文件：{base}）")
              if abi_tag not in base:
                  name_part, ext_part = os.path.splitext(base)
                  tagged_base = f"{name_part}-{abi_tag}{ext_part}"
              else:
                  tagged_base = base
              target_apk = os.path.join("artifacts-out", f"{safe_name}_{build_type}_{tagged_base}")
              shutil.copy2(apk, target_apk)
              size = os.path.getsize(target_apk)
              print(f"{target_apk} ({size} bytes)")
          PYEOF

      - name: Upload APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: android-apk-output
          path: artifacts-out/*.apk
          if-no-files-found: error
```

## 2. `app/build.gradle.kts`

```kotlin
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun sanitizeAppName(raw: String?): String {
    val cleaned = (raw ?: "")
        .replace(Regex("[\\p{Cntrl}]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
    return cleaned.ifEmpty { "SlimApp" }
}

fun normalizeAbiMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
    "both" -> "both"
    "armeabi-v7a" -> "armeabi-v7a"
    else -> "arm64-v8a"
}

val appIdOverride = (findProperty("APP_ID") as String?)?.takeIf { it.isNotBlank() } ?: "com.example.slimapp"
val appNameOverride = sanitizeAppName(findProperty("APP_NAME") as String?)
val abiMode = normalizeAbiMode(findProperty("ABI_MODE") as String?)

val keystoreFile = file("${rootDir}/release-keystore.jks")
val keystorePropsFile = file("${rootDir}/keystore.properties")
val hasKeystoreFile = keystoreFile.exists()
val hasKeystoreProps = keystorePropsFile.exists()
val hasReleaseKey = hasKeystoreFile && hasKeystoreProps
val keystoreProps = Properties().apply {
    if (hasKeystoreProps) {
        load(keystorePropsFile.inputStream())
    }
}

android {
    namespace = appIdOverride
    compileSdk = 35

    defaultConfig {
        applicationId = appIdOverride
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        resValue("string", "app_name", appNameOverride)
    }

    signingConfigs {
        create("releaseConfig") {
            if (hasReleaseKey) {
                storeFile = keystoreFile
                storePassword = keystoreProps.getProperty("storePassword", "")
                keyAlias = keystoreProps.getProperty("keyAlias", "")
                keyPassword = keystoreProps.getProperty("keyPassword", "")
            }
        }
    }

    buildTypes {
        release {
            // 面向极简原生无重反射模板启用 R8 与资源缩减；后续引入反射、序列化或三方库时需同步审视 proguard-rules.pro
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseKey) {
                signingConfigs.getByName("releaseConfig")
            } else {
                val reason = when {
                    !hasKeystoreFile && !hasKeystoreProps -> "未检测到 release-keystore.jks 与 keystore.properties"
                    !hasKeystoreFile -> "未检测到 release-keystore.jks"
                    else -> "未检测到 keystore.properties"
                }
                val fallbackDebug = signingConfigs.findByName("debug") ?: signingConfigs.maybeCreate("debug")
                if (fallbackDebug.storeFile == null) {
                    logger.warn("[SlimApp] $reason，且当前 debug signingConfig 未配置 storeFile，release 签名回退可能不完整。")
                } else {
                    logger.warn("[SlimApp] $reason，release 构建将回退使用 debug 签名（非正式发布签名，发布前请配置正式签名）。")
                }
                fallbackDebug
            }
        }
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            when (abiMode) {
                "both" -> include("arm64-v8a", "armeabi-v7a")
                "armeabi-v7a" -> include("armeabi-v7a")
                else -> include("arm64-v8a")
            }
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = false
        buildConfig = false
    }

    packaging {
        resources {
            // 极简原生构建剥离 Kotlin 元数据与调试探针以压体积；若引入反射或依赖元数据读取的库，需酌情放宽
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.version",
                "META-INF/proguard/*",
                "kotlin/**",
                "**.kotlin_builtins",
                "**.kotlin_metadata",
                "DebugProbesKt.bin"
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
}
```

## 3. `app/proguard-rules.pro`

```proguard
# 极简原生 Activity 瘦身配置
# 后续如引入反射、JSON 解析或特定库，可在此补充 -keep 规则
```

## 4. `app/src/main/java/com/example/slimapp/MainActivity.kt`

```kotlin
package com.example.slimapp

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val titleView = findViewById<TextView>(R.id.tvTitle)
        titleView.text = getString(R.string.app_name)
    }
}
```

## 5. `app/src/main/res/layout/activity_main.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<FrameLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent">

    <TextView
        android:id="@+id/tvTitle"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="center"
        android:textSize="22sp" />

</FrameLayout>
```

## 6. `app/src/main/res/values/themes.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.SlimApp" parent="@android:style/Theme.DeviceDefault.Light.NoActionBar" />
</resources>
```

## 7. `app/src/main/AndroidManifest.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <application
        android:allowBackup="false"
        android:icon="@mipmap/ic_app_icon"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.SlimApp">

        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

    </application>

</manifest>
```

## 【新功能需求】

在这里写明你要实现的界面、交互或逻辑：

* （例如：……）