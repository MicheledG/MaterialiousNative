// Generates the golden fixtures the Kotlin wire tests compare against, with LuanRT's `googlevideo`
// encoders (MIT) as the reference implementation:
//   MATERIALIOUS_WEB_DIR=<checkout>/materialious node golden.mjs <outDir>
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const web = process.env.MATERIALIOUS_WEB_DIR;
const protos = await import(pathToFileURL(path.join(web, 'node_modules/googlevideo/dist/src/exports/protos.js')).href);
const out = process.argv[2];
fs.mkdirSync(out, { recursive: true });
const hex = (u8) => Buffer.from(u8).toString('hex');
const u8 = (s) => new Uint8Array(Buffer.from(s, 'utf8'));

// ---- request ---------------------------------------------------------------------------
const request = {
  clientAbrState: {
    playerTimeMs: '15000', audioTrackId: 'en.4', clientViewportIsFlexible: false, drcEnabled: false, enableVoiceBoost: false,
    mediaCapabilities: {
      videoFormatCapabilities: [{ videoCodec: 2, maxWidth: 1280, maxHeight: 720, maxFramerate: 30, is10BitSupported: false, maxBitrateBps: 1500000, efficient: true }],
      audioFormatCapabilities: [{ audioCodec: 1, numChannels: 2, spatialCapabilityBitmask: 0 }],
      hdrModeBitmask: 3
    },
    stickyResolution: 720, elapsedWallTimeMs: '8123', timeSinceLastActionMs: '8123', timeSinceLastSeek: '8123',
    bandwidthEstimate: '2500000', visibility: 2, enableSabrHostFallback: true, supportsChangeType: false,
    enabledTrackTypesBitfield: 0
  },
  bufferedRanges: [
    { formatId: { itag: 136, lastModified: '1757340302000000' }, startTimeMs: '', durationMs: '15000', startSegmentIndex: 1, endSegmentIndex: 3, timeRange: { startTicks: '0', durationTicks: '15000', timescale: 1000 } },
    { formatId: { itag: 140, lastModified: '1757340302000000', xtags: 'CgYKBGFjb250EgxvcmlnaW5hbA==' }, startTimeMs: '0', durationMs: '15010', startSegmentIndex: 1, endSegmentIndex: 3, timeRange: { startTicks: '0', durationTicks: '15010', timescale: 1000 } }
  ],
  ssapPlaybackInfos: [],
  initializationFormatIds: [{ itag: 136, lastModified: '1757340302000000' }, { itag: 140, lastModified: '1757340302000000' }],
  selectedAudioFormatIds: [{ itag: 140, lastModified: '1757340302000000' }],
  selectedVideoFormatIds: [{ itag: 136, lastModified: '1757340302000000' }],
  selectedCaptionFormatIds: [],
  videoPlaybackUstreamerConfig: new Uint8Array([1, 2, 3, 250, 251, 252]),
  streamerContext: {
    clientInfo: { clientName: 1, clientVersion: '2.20261208.00.00', osName: 'Windows', osVersion: '10.0' },
    playbackCookie: new Uint8Array([9, 8, 7, 200]),
    unsentSabrContexts: [4, 7],
    sabrContexts: [{ type: 3, value: new Uint8Array([5, 6, 7]) }],
    poToken: new Uint8Array([0xaa, 0xbb, 0xcc, 0xdd, 0x01])
  },
  field1000: []
};
fs.writeFileSync(path.join(out, 'request-mid.hex'), hex(protos.VideoPlaybackAbrRequest.encode(request).finish()));

// The first request of a session, as SabrStream builds it: zeros are set, not absent.
const first = structuredClone(request);
first.clientAbrState.playerTimeMs = '0';
first.clientAbrState.elapsedWallTimeMs = '0';
first.clientAbrState.timeSinceLastActionMs = '0';
first.clientAbrState.timeSinceLastSeek = '0';
first.clientAbrState.bandwidthEstimate = '0';
first.clientAbrState.enableVoiceBoost = false;
first.bufferedRanges = [];
first.initializationFormatIds = [];
first.streamerContext = { clientInfo: first.streamerContext.clientInfo, poToken: request.streamerContext.poToken, unsentSabrContexts: [], sabrContexts: [] };
first.videoPlaybackUstreamerConfig = request.videoPlaybackUstreamerConfig;
fs.writeFileSync(path.join(out, 'request-first.hex'), hex(protos.VideoPlaybackAbrRequest.encode(first).finish()));

// ---- response messages --------------------------------------------------------------------
const mediaHeader = { headerId: 3, videoId: 'dQw4w9WgXcQ', itag: 136, lmt: '1757340302000000', xtags: '', isInitializationSegment: false, segmentNum: 4, bitrateBps: '1200000', startMs: '15000', durationMs: '5000', formatId: { itag: 136, lastModified: '1757340302000000' }, segmentLengthBytes: '64000', timeRange: { startTicks: '15000', durationTicks: '5000', timescale: 1000 } };
const messages = {
  mediaHeader: [protos.MediaHeader.encode(mediaHeader).finish(), mediaHeader],
  nextRequestPolicy: [protos.NextRequestPolicy.encode({ targetAudioReadaheadMs: 3000, targetVideoReadaheadMs: 4000, maxTimeSinceLastRequestMs: 5000, backoffTimeMs: 250, minAudioReadaheadMs: 1, minVideoReadaheadMs: 2, playbackCookie: new Uint8Array([1, 1, 2, 3, 5, 8]), videoId: 'dQw4w9WgXcQ', sendInitialSabrRequest: false }).finish(), null],
  streamProtectionStatus: [protos.StreamProtectionStatus.encode({ status: 2, maxRetries: 5 }).finish(), null],
  sabrRedirect: [protos.SabrRedirect.encode({ url: 'https://rr3---sn-x.googlevideo.com/videoplayback?sabr=1&x=1' }).finish(), null],
  sabrError: [protos.SabrError.encode({ type: 'sabr.media_serving_enforcement_id_error', code: 3 }).finish(), null],
  formatInitializationMetadata: [protos.FormatInitializationMetadata.encode({ videoId: 'dQw4w9WgXcQ', formatId: { itag: 140, lastModified: '1757340302000000' }, endTimeMs: '212000', endSegmentNum: '43', mimeType: 'audio/mp4; codecs="mp4a.40.2"', endTimeTicks: '212000', endTimeTimescale: '1000' }).finish(), null],
  sabrContextUpdate: [protos.SabrContextUpdate.encode({ type: 2, scope: 1, value: new Uint8Array([4, 4, 4]), sendByDefault: true, writePolicy: 2 }).finish(), null],
  sabrContextSendingPolicy: [protos.SabrContextSendingPolicy.encode({ startPolicy: [1, 2], stopPolicy: [3], discardPolicy: [4, 5] }).finish(), null],
  sabrSeek: [protos.SabrSeek.encode({ seekMediaTime: '90000', seekMediaTimescale: 1000, seekSource: 10 }).finish(), null],
  reloadPlaybackContext: [protos.ReloadPlaybackContext.encode({ reloadPlaybackParams: { token: 'reload-token-123' } }).finish(), null]
};
const golden = {};
for (const [k, [bytes]] of Object.entries(messages)) golden[k] = hex(bytes);
fs.writeFileSync(path.join(out, 'messages.json'), JSON.stringify(golden, null, 2) + '\n');
console.log('wrote', out);
