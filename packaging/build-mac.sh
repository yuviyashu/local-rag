#!/usr/bin/env bash
# Builds the macOS installer: target/installer/Local RAG-<version>.dmg
# Needs: JDK 21+ (with jpackage), Maven, and Node/npm (the UI is built from ui/).
set -euo pipefail

cd "$(dirname "$0")/.."
APP_VERSION="${APP_VERSION:-1.0.0}"   # macOS requires the first number to be 1 or higher
UI_DIR="ui"

echo "==> Building the UI"
(cd "$UI_DIR" && npm ci && npm run build)

echo "==> Building the app (UI bundled inside)"
mvn -B clean package

JAR=$(basename target/local-rag-poc-*.jar)
rm -rf target/jpackage-input target/installer
mkdir -p target/jpackage-input
cp "target/$JAR" target/jpackage-input/

echo "==> Packaging with jpackage"
jpackage \
  --type dmg \
  --name "Local RAG" \
  --app-version "$APP_VERSION" \
  --vendor "Local RAG" \
  --description "Private answers from your own documents" \
  --input target/jpackage-input \
  --main-jar "$JAR" \
  --dest target/installer \
  --mac-package-identifier com.yuvaraj.localrag \
  --java-options "--add-modules=jdk.incubator.vector" \
  --java-options "-Xmx2g" \
  --java-options "-Dapple.awt.UIElement=true" \
  --arguments "--rag.desktop.enabled=true"

echo "==> Done: $(ls target/installer/*.dmg)"
