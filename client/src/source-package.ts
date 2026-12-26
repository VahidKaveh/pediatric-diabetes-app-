/* Source package download for the manager.
 *
 * The files come from the owner-authorized getSourcePackage server
 * action (manager PIN required when set); no source text is embedded in
 * this client bundle, so a denied/public viewer cannot extract it from
 * the page. The zip is assembled here in the browser; the food bank is
 * serialized from the already-bundled JSON and the icons are fetched
 * from the bundled assets. The package contains code, schema,
 * migrations, config samples and docs only — never the family log,
 * doctor-order values, the manager PIN, API tokens, or any secret.
 */
// @ts-ignore - asset import, resolved by the bundler to a URL string
import icon192Url from "./assets/icon-192.png";
// @ts-ignore - asset import, resolved by the bundler to a URL string
import icon512Url from "./assets/icon-512.png";
// @ts-ignore - asset import, resolved by the bundler to a URL string
import font400Url from "./assets/vazirmatn-400.woff2";
// @ts-ignore - asset import, resolved by the bundler to a URL string
import font700Url from "./assets/vazirmatn-700.woff2";
// @ts-ignore - asset import, resolved by the bundler to a URL string
import fontLatin400Url from "./assets/vazirmatn-latin-400.woff2";
// @ts-ignore - asset import, resolved by the bundler to a URL string
import fontLatin700Url from "./assets/vazirmatn-latin-700.woff2";

export interface SourceFile { path: string; content: string }

interface ZipEntry { path: string; data: Uint8Array }

/* ---------- minimal ZIP writer (store + deflate-raw when available) ---------- */

const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    table[n] = c >>> 0;
  }
  return table;
})();

function crc32(data: Uint8Array): number {
  let crc = 0xffffffff;
  for (const byte of data) {
    crc = (CRC_TABLE[(crc ^ byte) & 0xff] ?? 0) ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

async function deflateRaw(data: Uint8Array): Promise<Uint8Array | null> {
  try {
    if (typeof CompressionStream === "undefined") return null;
    const stream = new Blob([data as BlobPart]).stream()
      .pipeThrough(new CompressionStream("deflate-raw"));
    return new Uint8Array(await new Response(stream).arrayBuffer());
  } catch { return null; }
}

async function buildZip(entries: ZipEntry[]): Promise<Blob> {
  const enc = new TextEncoder();
  const chunks: Uint8Array[] = [];
  const central: Uint8Array[] = [];
  let offset = 0;
  const now = new Date();
  const dosTime = ((now.getHours() & 31) << 11) | ((now.getMinutes() & 63) << 5)
    | ((Math.floor(now.getSeconds() / 2)) & 31);
  const dosDate = (((Math.max(1980, now.getFullYear()) - 1980) & 127) << 9)
    | (((now.getMonth() + 1) & 15) << 5) | (now.getDate() & 31);

  for (const entry of entries) {
    const name = enc.encode(entry.path);
    const crc = crc32(entry.data);
    const compressed = await deflateRaw(entry.data);
    const useDeflate = compressed !== null && compressed.length < entry.data.length;
    const payload = useDeflate ? compressed : entry.data;
    const method = useDeflate ? 8 : 0;

    const local = new DataView(new ArrayBuffer(30));
    local.setUint32(0, 0x04034b50, true);
    local.setUint16(4, 20, true);
    local.setUint16(6, 0x0800, true); // UTF-8 file names
    local.setUint16(8, method, true);
    local.setUint16(10, dosTime, true);
    local.setUint16(12, dosDate, true);
    local.setUint32(14, crc, true);
    local.setUint32(18, payload.length, true);
    local.setUint32(22, entry.data.length, true);
    local.setUint16(26, name.length, true);
    local.setUint16(28, 0, true);
    chunks.push(new Uint8Array(local.buffer), name, payload);

    const cen = new DataView(new ArrayBuffer(46));
    cen.setUint32(0, 0x02014b50, true);
    cen.setUint16(4, 20, true);
    cen.setUint16(6, 20, true);
    cen.setUint16(8, 0x0800, true);
    cen.setUint16(10, method, true);
    cen.setUint16(12, dosTime, true);
    cen.setUint16(14, dosDate, true);
    cen.setUint32(16, crc, true);
    cen.setUint32(20, payload.length, true);
    cen.setUint32(24, entry.data.length, true);
    cen.setUint16(28, name.length, true);
    cen.setUint32(42, offset, true);
    central.push(new Uint8Array(cen.buffer), name);

    offset += 30 + name.length + payload.length;
  }

  const centralSize = central.reduce((sum, c) => sum + c.length, 0);
  const end = new DataView(new ArrayBuffer(22));
  end.setUint32(0, 0x06054b50, true);
  end.setUint16(8, entries.length, true);
  end.setUint16(10, entries.length, true);
  end.setUint32(12, centralSize, true);
  end.setUint32(16, offset, true);

  return new Blob([...chunks, ...central, new Uint8Array(end.buffer)] as BlobPart[],
    { type: "application/zip" });
}

/* ---------- download / share ---------- */

export async function downloadBlobFile(blob: Blob, filename: string): Promise<void> {
  const file = new File([blob], filename, { type: blob.type });
  const nav = navigator as Navigator & {
    canShare?: (data: { files: File[] }) => boolean;
    share?: (data: { files: File[]; title?: string }) => Promise<void>;
  };
  // In the Android WebView a plain download may go nowhere; the share
  // sheet (files app, messenger, mail) is the reliable path there.
  if (nav.canShare?.({ files: [file] }) && nav.share) {
    try { await nav.share({ files: [file], title: filename }); return; }
    catch { /* user cancelled or share failed: fall through to download */ }
  }
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}

export async function downloadTextFile(filename: string, text: string): Promise<void> {
  await downloadBlobFile(new Blob([text], { type: "text/markdown;charset=utf-8" }), filename);
}

/** Builds and saves diabetes-app-source.zip from the server-provided
 *  files. Icons are fetched from the bundled assets; if that fails the
 *  zip still ships without them. */
export async function downloadSourcePackage(
  files: SourceFile[], foodBankJson: string,
): Promise<void> {
  const enc = new TextEncoder();
  const entries: ZipEntry[] = [
    ...files.map((f) => ({ path: f.path, data: enc.encode(f.content) })),
    { path: "client/src/food-bank.json", data: enc.encode(foodBankJson) },
  ];
  for (const [path, url] of [
    ["public/icons/icon-192.png", icon192Url],
    ["public/icons/icon-512.png", icon512Url],
    ["client/src/assets/icon-192.png", icon192Url],
    ["client/src/assets/icon-512.png", icon512Url],
    ["public/fonts/vazirmatn-400.woff2", font400Url],
    ["public/fonts/vazirmatn-700.woff2", font700Url],
    ["public/fonts/vazirmatn-latin-400.woff2", fontLatin400Url],
    ["public/fonts/vazirmatn-latin-700.woff2", fontLatin700Url],
    ["client/src/assets/vazirmatn-400.woff2", font400Url],
    ["client/src/assets/vazirmatn-700.woff2", font700Url],
    ["client/src/assets/vazirmatn-latin-400.woff2", fontLatin400Url],
    ["client/src/assets/vazirmatn-latin-700.woff2", fontLatin700Url],
  ] as const) {
    try {
      const res = await fetch(url);
      if (res.ok) entries.push({ path, data: new Uint8Array(await res.arrayBuffer()) });
    } catch { /* icons are optional in the package */ }
  }
  const zip = await buildZip(entries);
  await downloadBlobFile(zip, "diabetes-app-source.zip");
}
