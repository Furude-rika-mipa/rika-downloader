'use strict';
const http = require('http');
const https = require('https');
const tls = require('tls');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const NIGHTLY_REPO = 'yt-dlp/yt-dlp-nightly-builds';
const LATEST_RELEASE_API = `https://api.github.com/repos/${NIGHTLY_REPO}/releases/latest`;
const MIN_EXE_BYTES = 1024 * 1024;
const MAX_EXE_BYTES = 100 * 1024 * 1024;
const MAX_TEXT_BYTES = 2 * 1024 * 1024;
const USER_AGENT = 'RikaDownloader-YtDlpUpdater';
const VERSION_PATTERN = /^\d{4}\.\d{2}\.\d{2}(?:\.\d+)?$/;

function isSafeReleaseUrl(raw) {
  try {
    const u = new URL(raw);
    if (u.protocol !== 'https:' || u.username || u.password) return false;
    if (u.hostname === 'github.com') {
      return u.pathname.startsWith(`/${NIGHTLY_REPO}/releases/download/`);
    }
    if (u.hostname === 'objects.githubusercontent.com' || u.hostname === 'release-assets.githubusercontent.com') {
      return true;
    }
    if (u.hostname === 'ghfast.top') {
      return u.pathname.startsWith(`/https://github.com/${NIGHTLY_REPO}/releases/download/`);
    }
    if (u.hostname === 'api.github.com') {
      return u.pathname === `/repos/${NIGHTLY_REPO}/releases/latest`;
    }
    return false;
  } catch {
    return false;
  }
}

function parseSha256Sums(text, filename = 'yt-dlp.exe') {
  if (typeof text !== 'string' || !text.trim()) return null;
  for (const line of text.split(/\r?\n/)) {
    const m = line.trim().match(/^([a-fA-F0-9]{64})\s+\*?([^\s]+)$/);
    if (m && m[2] === filename) return m[1].toLowerCase();
  }
  return null;
}

function parseDigestSha256(digest) {
  if (typeof digest !== 'string') return null;
  const m = digest.trim().match(/^sha256:([a-fA-F0-9]{64})$/i);
  return m ? m[1].toLowerCase() : null;
}

function buildManifestEntry(version, sha256) {
  const base = `https://github.com/${NIGHTLY_REPO}/releases/download/${encodeURIComponent(version)}/yt-dlp.exe`;
  return {
    channel: 'nightly',
    version,
    sha256: sha256.toLowerCase(),
    urls: [base, `https://ghfast.top/${base}`],
  };
}

function openConnectSocket(proxyUrl, targetHost, targetPort, timeoutMs) {
  return new Promise((resolve, reject) => {
    const proxy = new URL(proxyUrl);
    if (proxy.protocol !== 'http:') return reject(new Error('不支持的代理协议'));
    const req = http.request({
      host: proxy.hostname,
      port: Number(proxy.port) || 80,
      method: 'CONNECT',
      path: `${targetHost}:${targetPort}`,
      timeout: timeoutMs,
    });
    req.once('connect', (res, socket) => {
      if (res.statusCode !== 200) {
        socket.destroy();
        return reject(new Error(`代理连接失败 (${res.statusCode})`));
      }
      const secure = tls.connect({ socket, servername: targetHost });
      secure.once('error', reject);
      secure.once('secureConnect', () => resolve(secure));
    });
    req.once('timeout', () => { req.destroy(new Error('代理连接超时')); });
    req.once('error', reject);
    req.end();
  });
}

async function httpsGet(rawUrl, { proxyUrl = '', timeoutMs = 25000, redirects = 0, headers = {} } = {}) {
  if (redirects > 5) throw new Error('重定向次数过多');
  if (!isSafeReleaseUrl(rawUrl)) throw new Error('拒绝访问非官方下载地址');
  const target = new URL(rawUrl);
  let socket = null;
  if (proxyUrl && /^http:\/\//i.test(proxyUrl)) {
    try { socket = await openConnectSocket(proxyUrl, target.hostname, Number(target.port) || 443, timeoutMs); }
    catch { socket = null; }
  }
  return new Promise((resolve, reject) => {
    const options = {
      hostname: target.hostname,
      port: Number(target.port) || 443,
      path: target.pathname + target.search,
      method: 'GET',
      timeout: timeoutMs,
      headers: {
        'User-Agent': USER_AGENT,
        ...headers,
      },
    };
    if (socket) {
      options.createConnection = () => socket;
    }
    const req = https.request(options, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        const nextUrl = new URL(res.headers.location, target).href;
        res.resume();
        resolve(httpsGet(nextUrl, { proxyUrl, timeoutMs, redirects: redirects + 1, headers }));
        return;
      }
      if (res.statusCode !== 200) {
        res.resume();
        reject(new Error(`下载源返回 HTTP ${res.statusCode}`));
        return;
      }
      resolve(res);
    });
    req.once('timeout', () => { req.destroy(new Error('连接超时')); });
    req.once('error', (err) => {
      if (socket && !socket.destroyed) socket.destroy();
      reject(err);
    });
    req.end();
  });
}

async function readStreamText(res, limitBytes = MAX_TEXT_BYTES) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    res.on('data', (chunk) => {
      total += chunk.length;
      if (total > limitBytes) {
        res.destroy(new Error('响应内容过大'));
        return;
      }
      chunks.push(chunk);
    });
    res.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    res.on('error', reject);
  });
}

async function downloadToFileVerified(urls, destPath, expectedSha256, { proxyUrl = '', timeoutMs = 180000 } = {}) {
  const partPath = `${destPath}.part`;
  let lastError = null;
  for (const url of urls) {
    if (!isSafeReleaseUrl(url)) {
      lastError = new Error('拒绝访问非官方下载地址');
      continue;
    }
    let out = null;
    try {
      if (fs.existsSync(partPath)) fs.unlinkSync(partPath);
      const res = await httpsGet(url, { proxyUrl, timeoutMs });
      const hash = crypto.createHash('sha256');
      let size = 0;
      out = fs.createWriteStream(partPath, { flags: 'w' });
      await new Promise((resolve, reject) => {
        res.on('data', (chunk) => {
          size += chunk.length;
          if (size > MAX_EXE_BYTES) {
            res.destroy(new Error('下载文件超出安全大小限制'));
            return;
          }
          hash.update(chunk);
        });
        res.on('error', reject);
        out.on('error', reject);
        out.on('finish', resolve);
        res.pipe(out);
      });
      out = null;
      if (size < MIN_EXE_BYTES) throw new Error('下载文件过小，可能不完整');
      const actual = hash.digest('hex');
      if (actual !== expectedSha256.toLowerCase()) {
        throw new Error('SHA-256 校验未通过，已拒绝替换');
      }
      fs.renameSync(partPath, destPath);
      return actual;
    } catch (error) {
      lastError = error;
      if (out) { try { out.destroy(); } catch {} }
      try { if (fs.existsSync(partPath)) fs.unlinkSync(partPath); } catch {}
    }
  }
  throw lastError || new Error('所有下载源均失败');
}

function writeManifestAtomic(manifestPath, entry) {
  const raw = fs.readFileSync(manifestPath, 'utf8');
  const data = JSON.parse(raw);
  data.ytDlp = entry;
  const tmpPath = `${manifestPath}.tmp`;
  fs.writeFileSync(tmpPath, JSON.stringify(data, null, 2) + '\n', 'utf8');
  fs.renameSync(tmpPath, manifestPath);
  return data;
}

async function updateYtDlp({ root, manifestPath, currentVersion = '', currentSha256 = '', proxyUrl = '' }) {
  const res = await httpsGet(LATEST_RELEASE_API, {
    proxyUrl,
    timeoutMs: 25000,
    headers: { Accept: 'application/vnd.github+json' },
  });
  const release = JSON.parse(await readStreamText(res));
  const version = typeof release.tag_name === 'string' ? release.tag_name.trim() : '';
  if (!VERSION_PATTERN.test(version)) throw new Error('无法识别最新的 yt-dlp 版本号');

  const assets = Array.isArray(release.assets) ? release.assets : [];
  const exeAsset = assets.find((a) => a && a.name === 'yt-dlp.exe');
  const sumsAsset = assets.find((a) => a && a.name === 'SHA2-256SUMS');
  if (!exeAsset || typeof exeAsset.browser_download_url !== 'string') {
    throw new Error('最新版本中未找到 yt-dlp.exe');
  }

  let expectedSha = parseDigestSha256(exeAsset.digest);
  if (sumsAsset && typeof sumsAsset.browser_download_url === 'string' && isSafeReleaseUrl(sumsAsset.browser_download_url)) {
    const sumsRes = await httpsGet(sumsAsset.browser_download_url, { proxyUrl, timeoutMs: 25000 });
    const sumsSha = parseSha256Sums(await readStreamText(sumsRes), 'yt-dlp.exe');
    if (sumsSha && expectedSha && sumsSha !== expectedSha) {
      throw new Error('官方校验值不一致，已取消更新');
    }
    expectedSha = expectedSha || sumsSha;
  }
  if (!expectedSha || !/^[a-f0-9]{64}$/.test(expectedSha)) {
    throw new Error('缺少官方 SHA-256 校验值，已取消更新');
  }

  const destPath = path.join(root, 'bin', 'yt-dlp.exe');
  if (version === currentVersion && expectedSha === String(currentSha256 || '').toLowerCase() && fs.existsSync(destPath)) {
    return {
      ok: true,
      updated: false,
      version,
      previousVersion: currentVersion,
      sha256: expectedSha,
      message: `yt-dlp 已是最新版本（${version}）`,
    };
  }

  const entry = buildManifestEntry(version, expectedSha);
  const candidateUrls = [exeAsset.browser_download_url, ...entry.urls.filter((u) => u !== exeAsset.browser_download_url)];
  await downloadToFileVerified(candidateUrls, destPath, expectedSha, { proxyUrl, timeoutMs: 180000 });
  writeManifestAtomic(manifestPath, entry);

  return {
    ok: true,
    updated: true,
    version,
    previousVersion: currentVersion,
    sha256: expectedSha,
    entry,
    executable: destPath,
    message: `yt-dlp 已更新至 ${version}`,
  };
}

module.exports = {
  isSafeReleaseUrl,
  parseSha256Sums,
  parseDigestSha256,
  buildManifestEntry,
  updateYtDlp,
};
