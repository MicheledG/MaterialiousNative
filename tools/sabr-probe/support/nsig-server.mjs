// Dev stand-in for the backend's `POST /api/nsig` until the server is deployed with it: the same
// handler (materialious/shared/src/nsig.ts) on a local port, no authentication, loopback only.
//   MATERIALIOUS_WEB_DIR=<checkout>/materialious node nsig-server.mjs [port]
import http from 'node:http';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const web = process.env.MATERIALIOUS_WEB_DIR;
if (!web) throw new Error('MATERIALIOUS_WEB_DIR is not set');
const { answerNsigRequest, NsigService } = await import(pathToFileURL(path.join(web, 'shared/dist/nsig.js')).href);
const service = new NsigService();
const port = Number(process.argv[2] ?? 8791);

http
  .createServer(async (req, res) => {
    if (req.method !== 'POST' || req.url !== '/api/nsig') {
      res.writeHead(404).end();
      return;
    }
    let text = '';
    for await (const chunk of req) text += chunk;
    let body;
    try {
      body = JSON.parse(text);
    } catch {
      res.writeHead(400).end();
      return;
    }
    const answer = await answerNsigRequest(body, service);
    res.writeHead(answer.status, { 'content-type': 'application/json' }).end(JSON.stringify(answer.body));
  })
  .listen(port, '127.0.0.1', () => console.log(`nsig stand-in on http://127.0.0.1:${port}`));
