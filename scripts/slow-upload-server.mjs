// A small stand-in for the videos API's upload routes, for the slow-line test (scripts/ci-slow-upload.sh).
// It keeps nothing of a piece whose connection broke: the real server never sees one, the edge in front of it hands a
// request over only when it is whole. Each byte is checked against the pattern SlowUploadTest writes. Node 20 or newer, no packages.
//   node slow-upload-server.mjs PORT [CHUNK_BYTES]      GET /state tells what arrived
import http from 'node:http';

const port = Number(process.argv[2]);
const chunkSize = Number(process.argv[3] ?? 64 * 1024 * 1024);
const state = { initiates: 0, creates: 0, completes: 0, size: 0, stored: 0, wrong: 0, breaks: 0 };

const expected = (i) => (i * 31 + (i >> 8) * 7) & 0xff;

function send(res, status, body, headers = {}) {
  const text = body === undefined ? '' : JSON.stringify(body);
  res.writeHead(status, { 'content-type': 'application/json', ...headers });
  res.end(text);
}

function session() {
  return {
    success: true,
    result: {
      videoId: 'v1',
      tusSessionId: 's1',
      ...(state.creates > 0 ? { tusUploadId: 'up1' } : {}),
      expiresAt: '2099-01-01T00:00:00Z',
      chunkSize,
      resumable: true,
      videoMetadata: { title: 't', uploadStatus: 'uploading' },
    },
  };
}

function patch(req, res) {
  if (Number(req.headers['upload-offset']) !== state.stored) {
    req.resume();
    send(res, 409, {}, { 'upload-offset': String(state.stored) });
    return;
  }
  const from = state.stored;
  const parts = [];
  req.on('data', (part) => parts.push(part));
  req.on('end', () => {
    if (state.stored !== from) return send(res, 409, {}, { 'upload-offset': String(state.stored) });
    for (const byte of Buffer.concat(parts)) {
      if (byte !== expected(state.stored)) state.wrong += 1;
      state.stored += 1;
    }
    res.writeHead(204, { 'upload-offset': String(state.stored) });
    res.end();
  });
  req.on('close', () => {
    if (!req.complete) state.breaks += 1;
  });
  req.on('error', () => {});
}

const server = http.createServer((req, res) => {
  const path = req.url.split('?')[0];
  if (req.method === 'PATCH') return patch(req, res);
  req.resume();
  if (req.method === 'GET' && path === '/state') return send(res, 200, state);
  if (req.method === 'POST' && path.endsWith('/upload/initiate')) {
    state.initiates += 1;
    return send(res, 200, session());
  }
  if (req.method === 'GET' && path.includes('/upload/resume/')) {
    if (state.size > 0 && state.stored >= state.size) {
      return send(res, 409, { success: false, error: 'Video upload already completed' });
    }
    return send(res, 200, session());
  }
  if (req.method === 'POST' && path.endsWith('/upload/complete')) {
    state.completes += 1;
    return send(res, 200, { success: true, result: { videoId: 'v1', status: 'processing', message: 'ok' } });
  }
  if (req.method === 'POST' && req.headers['upload-length']) {
    state.creates += 1;
    state.size = Number(req.headers['upload-length']);
    state.stored = 0;
    res.writeHead(201, { location: '/api/videos/tus/up1' });
    return res.end();
  }
  if (req.method === 'HEAD') {
    res.writeHead(200, { 'upload-offset': String(state.stored), 'upload-length': String(state.size) });
    return res.end();
  }
  return send(res, 404, { success: false, error: 'not found' });
});
server.requestTimeout = 0; // a piece may take long
server.listen(port, '127.0.0.1', () => console.log(JSON.stringify({ port })));
