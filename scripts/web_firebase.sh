#!/bin/sh
# Rebuilds web/js/vendor/firebase.js: the parts of the Firebase JS SDK the website uses, in one file.
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
cd "$TMP"
npm init -y >/dev/null
npm install firebase@13 esbuild >/dev/null
cat > entry.js <<'JS'
export { initializeApp } from "firebase/app";
export { getAuth, GoogleAuthProvider, signInWithPopup, signInWithRedirect, getRedirectResult, onAuthStateChanged, signOut, browserLocalPersistence, setPersistence } from "firebase/auth";
export { initializeFirestore, getFirestore, collection, query, where, getDocsFromServer, writeBatch, doc, connectFirestoreEmulator } from "firebase/firestore";
JS
npx esbuild entry.js --bundle --format=esm --minify --legal-comments=eof --outfile=firebase.js
VERSION="$(node -e "console.log(require('./node_modules/firebase/package.json').version)")"
{ echo "// Firebase JS SDK $VERSION (app, auth, firestore), bundled with esbuild by scripts/web_firebase.sh. Apache-2.0."; cat firebase.js; } > "$ROOT/web/js/vendor/firebase.js"
echo "wrote web/js/vendor/firebase.js ($VERSION)"
