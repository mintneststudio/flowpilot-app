// Applies FlowPilot native changes to the Capacitor-generated android/ project.
// Run after `npx cap add android`, before building.
const fs = require('fs');
const path = require('path');

const root = path.join(__dirname, '..');
const pkgDir = path.join(root, 'android/app/src/main/java/studio/mintnest/flowpilot');

function must(p) {
  if (!fs.existsSync(p)) throw new Error('Missing file: ' + p);
  return p;
}

// 1. Copy native plugin
fs.mkdirSync(pkgDir, { recursive: true });
fs.copyFileSync(
  must(path.join(root, 'native/FlowBrowserPlugin.java')),
  path.join(pkgDir, 'FlowBrowserPlugin.java')
);
console.log('plugin copied');

// 2. Register plugin in MainActivity
const mainPath = must(path.join(pkgDir, 'MainActivity.java'));
let main = fs.readFileSync(mainPath, 'utf8');
if (!main.includes('FlowBrowserPlugin')) {
  if (!main.includes('import android.os.Bundle;')) {
    main = main.replace(/(package [^;]+;)/, '$1\n\nimport android.os.Bundle;');
  }
  if (/void onCreate/.test(main)) {
    main = main.replace(/(super\.onCreate\([^)]*\);)/,
      'registerPlugin(FlowBrowserPlugin.class);\n        $1');
  } else {
    main = main.replace(/(public class MainActivity extends BridgeActivity \{)/,
      '$1\n    @Override\n    public void onCreate(Bundle savedInstanceState) {\n' +
      '        registerPlugin(FlowBrowserPlugin.class);\n' +
      '        super.onCreate(savedInstanceState);\n    }\n');
  }
  fs.writeFileSync(mainPath, main);
}
console.log('MainActivity patched');

// 3. androidx.webkit dependency (ProxyController)
const gradlePath = must(path.join(root, 'android/app/build.gradle'));
let gradle = fs.readFileSync(gradlePath, 'utf8');
if (!gradle.includes('androidx.webkit')) {
  gradle = gradle.replace(/dependencies\s*\{/,
    'dependencies {\n    implementation "androidx.webkit:webkit:1.12.1"');
  fs.writeFileSync(gradlePath, gradle);
}
gradle = gradle.replace(/versionCode\s+\d+/, 'versionCode 14')
  .replace(/versionName\s+"[^"]*"/, 'versionName "1.4"');
fs.writeFileSync(gradlePath, gradle);
console.log('build.gradle patched');

// 4. Allow http pages in the profile browser
const manifestPath = must(path.join(root, 'android/app/src/main/AndroidManifest.xml'));
let manifest = fs.readFileSync(manifestPath, 'utf8');
if (!manifest.includes('usesCleartextTraffic')) {
  manifest = manifest.replace(/<application/, '<application android:usesCleartextTraffic="true"');
  fs.writeFileSync(manifestPath, manifest);
}
console.log('AndroidManifest patched');
console.log('patch done');

// 5. App icon
for (const d of ['mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi']) {
  const src = path.join(root, 'native/icons/ic_launcher_' + d + '.png');
  const dir = path.join(root, 'android/app/src/main/res/mipmap-' + d);
  if (fs.existsSync(src) && fs.existsSync(dir)) {
    fs.copyFileSync(src, path.join(dir, 'ic_launcher.png'));
    fs.copyFileSync(src, path.join(dir, 'ic_launcher_round.png'));
    fs.copyFileSync(src, path.join(dir, 'ic_launcher_foreground.png'));
  }
}
console.log('icon copied');
