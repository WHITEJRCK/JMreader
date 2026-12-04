#!/bin/bash
# JMReader 构建脚本 —— 不需要 Gradle，只需要 JDK + Android SDK build-tools。
#
# 可用环境变量覆盖：
#   SDKJAR  android.jar 路径（默认从 ANDROID_HOME / ANDROID_SDK_ROOT 里找 android-27）
#   D8JAR   d8 的 jar（默认从 build-tools 目录里找 lib/d8.jar）
#   BT      build-tools 目录（默认取 $ANDROID_HOME/build-tools 下版本号最大的一个）
#   KS      签名密钥（默认 keystore/jmreader.jks）
set -e
cd "$(dirname "$0")"

# ---------- 定位 Android SDK ----------
SDK_ROOT=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$SDK_ROOT" ]; then
  for d in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" /usr/lib/android-sdk /opt/android-sdk; do
    [ -d "$d" ] && SDK_ROOT=$d && break
  done
fi
if [ -z "$SDK_ROOT" ]; then
  echo "找不到 Android SDK，请设置 ANDROID_HOME" >&2
  exit 1
fi

# build-tools：取版本号最大的
if [ -z "$BT" ]; then
  BT=$(ls -d "$SDK_ROOT"/build-tools/*/ 2>/dev/null | sort -V | tail -1)
  BT=${BT%/}
fi
if [ -z "$BT" ] || [ ! -x "$BT/aapt2" ]; then
  echo "找不到 build-tools（需要 aapt2 / zipalign / apksigner）" >&2
  exit 1
fi

# android.jar：优先 android-27，其次任意可用平台；再回退到随仓库/环境提供的 toolchain
if [ -z "$SDKJAR" ]; then
  for api in android-27 android-28 android-29 android-30 android-31 android-32 android-33; do
    if [ -f "$SDK_ROOT/platforms/$api/android.jar" ]; then
      SDKJAR=$SDK_ROOT/platforms/$api/android.jar
      break
    fi
  done
fi
if [ -z "$SDKJAR" ]; then
  for d in "$PWD/../toolchain" "$HOME/projects/toolchain" /root/projects/toolchain; do
    if [ -f "$d/android-27.jar" ]; then
      SDKJAR=$d/android-27.jar
      break
    fi
  done
fi
if [ -z "$SDKJAR" ] || [ ! -f "$SDKJAR" ]; then
  echo "找不到 android.jar，请设置 SDKJAR" >&2
  exit 1
fi

# d8 必须用 8.x：build-tools 自带的 lib/d8.jar 通常够用
if [ -z "$D8JAR" ]; then
  if [ -f "$BT/lib/d8.jar" ]; then
    D8JAR=$BT/lib/d8.jar
  else
    for d in "$PWD/../toolchain" "$HOME/projects/toolchain" /root/projects/toolchain; do
      if [ -f "$d/d8-34.jar" ]; then
        D8JAR=$d/d8-34.jar
        break
      fi
    done
  fi
fi
if [ -z "$D8JAR" ] || [ ! -f "$D8JAR" ]; then
  echo "找不到 d8.jar，请设置 D8JAR" >&2
  exit 1
fi

KS=${KS:-keystore/jmreader.jks}
if [ ! -f "$KS" ]; then
  echo "找不到签名密钥 $KS，请先生成（见 README）：" >&2
  echo "  keytool -genkeypair -keystore $KS -alias jmreader -keyalg RSA -keysize 2048 \\" >&2
  echo "          -validity 10950 -storepass android -keypass android \\" >&2
  echo "          -dname \"CN=JMReader, OU=Dev, O=Dev, L=NA, S=NA, C=CN\"" >&2
  exit 1
fi

echo "SDK   : $SDK_ROOT"
echo "BT    : $BT"
echo "d8    : $D8JAR"
echo "KS    : $KS"
echo

rm -rf build && mkdir -p build/classes

echo "== [1/7] javac =="
find src -name "*.java" > build/sources.txt
# 注意：这里必须用 -classpath，不能用 -bootclasspath，否则 lambda 的 LambdaMetafactory 解析不到
javac -nowarn -source 8 -target 8 -classpath "$SDKJAR" \
      -encoding UTF-8 -g -d build/classes @build/sources.txt

echo "== [2/7] strip MethodParameters =="
# javac 21 给 lambda 合成参数写了无名 MethodParameters 条目，d8/r8 会 NPE，这里直接打补丁剥掉
python3 tools/strip_params.py build/classes

echo "== [3/7] d8 =="
jar cf build/classes.jar -C build/classes .
# d8 的 --output 目录必须预先存在
java -cp "$D8JAR" com.android.tools.r8.D8 \
     --release --min-api 21 --lib "$SDKJAR" \
     --output build build/classes.jar

echo "== [4/7] aapt2 compile =="
"$BT/aapt2" compile --dir res -o build/res.zip

echo "== [5/7] aapt2 link =="
"$BT/aapt2" link -o build/unsigned.apk -I "$SDKJAR" \
     --manifest AndroidManifest.xml build/res.zip \
     --min-sdk-version 21 --target-sdk-version 30 --auto-add-overlay

echo "== [6/7] package =="
cd build && zip -q unsigned.apk classes.dex && cd ..
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

echo "== [7/7] sign =="
"$BT/apksigner" sign --ks "$KS" \
     --ks-pass pass:android --key-pass pass:android --ks-key-alias jmreader \
     --out build/jmclient.apk build/aligned.apk
"$BT/apksigner" verify build/jmclient.apk
echo "BUILD OK: $(stat -c %s build/jmclient.apk 2>/dev/null || stat -f %z build/jmclient.apk) bytes -> build/jmclient.apk"
