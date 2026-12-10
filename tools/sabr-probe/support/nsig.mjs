// Spike-only crutch: solves YouTube's `n` challenge with YouTube.js's own player-script analysis
// (the same code the web client runs). Usage:
//   MATERIALIOUS_WEB_DIR=<checkout>/materialious node nsig.mjs <base.js> <n> [<n> ...]
// Prints one transformed value per line. Production needs a native or backend solver (see
// docs/NATIVE-ANDROID.md, "SABR spike").
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const web = process.env.MATERIALIOUS_WEB_DIR;
if (!web) throw new Error('MATERIALIOUS_WEB_DIR is not set');
const dep = (p) => import(pathToFileURL(path.join(web, 'node_modules/youtubei.js', p)).href);
await dep('dist/src/platform/node.js').catch(() => import(pathToFileURL(path.join(web, 'node_modules/youtubei.js/dist/index.js')).href));
const { JsExtractor, JsAnalyzer } = await dep('dist/src/utils/index.js');
const { nsigMatcher } = await dep('dist/src/utils/javascript/matchers.js');
const { getNsigProcessorFn } = await dep('dist/src/utils/Utils.js');

const [, , playerFile, ...ns] = process.argv;
const js = fs.readFileSync(playerFile, 'utf8');
const analyzer = new JsAnalyzer(js, { extractions: [{ friendlyName: 'nsigFunction', match: nsigMatcher }] });
const built = new JsExtractor(analyzer).buildScript({ disallowSideEffectInitializers: true, exportRawValues: true });
for (const n of ns) {
  const result = new Function(`${built.output}\n${getNsigProcessorFn(n, '', '')}`)();
  process.stdout.write(`${result.n}\n`);
}
