// Adds the background-export service to the generated Android project (run after "npx cap add android").
//  - copies native/TFWorkPlugin.java + TFWorkService.java next to MainActivity and registers the plugin
//  - adds the permissions + <service> to the manifest (foreground service, wake lock, notifications)
import { readFileSync, writeFileSync, copyFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const cfg = JSON.parse(readFileSync(join(here, 'capacitor.config.json'), 'utf8'));
const main = join(here, 'android', 'app', 'src', 'main');
const pkgDir = join(main, 'java', ...cfg.appId.split('.'));
if (cfg.appId !== 'com.taiful.tfnewsstudio') throw new Error('appId changed — update the package line in native/*.java');

for (const f of ['TFWorkPlugin.java', 'TFWorkService.java']) copyFileSync(join(here, 'native', f), join(pkgDir, f));

const actPath = join(pkgDir, 'MainActivity.java');
let act = readFileSync(actPath, 'utf8');
if (!act.includes('TFWorkPlugin')) {
  if (!/public class MainActivity extends BridgeActivity \{\s*\}/.test(act)) throw new Error('MainActivity is not the default one — add registerPlugin(TFWorkPlugin.class) by hand');
  act = act.replace(/public class MainActivity extends BridgeActivity \{\s*\}/,
    'public class MainActivity extends BridgeActivity {\n' +
    '    @Override\n' +
    '    public void onCreate(android.os.Bundle savedInstanceState) {\n' +
    '        registerPlugin(TFWorkPlugin.class);\n' +
    '        super.onCreate(savedInstanceState);\n' +
    '    }\n' +
    '}');
  writeFileSync(actPath, act);
}

const manPath = join(main, 'AndroidManifest.xml');
let man = readFileSync(manPath, 'utf8');
if (!man.includes('TFWorkService')) {
  const perms = ['android.permission.FOREGROUND_SERVICE', 'android.permission.FOREGROUND_SERVICE_DATA_SYNC', 'android.permission.WAKE_LOCK', 'android.permission.POST_NOTIFICATIONS']
    .filter(x => !man.includes('"' + x + '"')).map(x => '    <uses-permission android:name="' + x + '" />').join('\n');
  man = man.replace('<uses-permission android:name="android.permission.INTERNET" />', '<uses-permission android:name="android.permission.INTERNET" />\n' + perms);
  man = man.replace('</application>', '        <service android:name=".TFWorkService" android:exported="false" android:foregroundServiceType="dataSync" />\n    </application>');
  if (!man.includes('TFWorkService') || !man.includes('FOREGROUND_SERVICE_DATA_SYNC')) throw new Error('could not add the export service to the manifest');
  writeFileSync(manPath, man);
}
if (!readFileSync(actPath, 'utf8').includes('TFWorkPlugin')) throw new Error('plugin not registered');
console.log('background export service added');
