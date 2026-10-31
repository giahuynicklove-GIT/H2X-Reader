// IndexedDB: recent documents (+ their files) and a small key/value area.
const DB_NAME = "h2x-reader";
let dbp = null;

function db() {
  if (!dbp) {
    dbp = new Promise((resolve, reject) => {
      const r = indexedDB.open(DB_NAME, 1);
      r.onupgradeneeded = () => {
        const d = r.result;
        d.createObjectStore("docs", { keyPath: "id" });
        d.createObjectStore("blobs");
        d.createObjectStore("kv");
      };
      r.onsuccess = () => resolve(r.result);
      r.onerror = () => reject(r.error);
    });
  }
  return dbp;
}

async function tx(store, mode, fn) {
  const d = await db();
  return new Promise((resolve, reject) => {
    const t = d.transaction(store, mode);
    const s = t.objectStore(store);
    const req = fn(s);
    t.oncomplete = () => resolve(req ? req.result : undefined);
    t.onerror = () => reject(t.error);
    t.onabort = () => reject(t.error);
  });
}

export const kv = {
  get: (k) => tx("kv", "readonly", (s) => s.get(k)),
  set: (k, v) => tx("kv", "readwrite", (s) => s.put(v, k)),
  del: (k) => tx("kv", "readwrite", (s) => s.delete(k)),
};

export const docs = {
  list: () => tx("docs", "readonly", (s) => s.getAll()),
  get: (id) => tx("docs", "readonly", (s) => s.get(id)),
  put: (meta) => tx("docs", "readwrite", (s) => s.put(meta)),
  blob: (id) => tx("blobs", "readonly", (s) => s.get(id)),
  putBlob: (id, blob) => tx("blobs", "readwrite", (s) => s.put(blob, id)),
  async remove(id) {
    await tx("docs", "readwrite", (s) => s.delete(id));
    await tx("blobs", "readwrite", (s) => s.delete(id));
  },
  async clear() {
    await tx("docs", "readwrite", (s) => s.clear());
    await tx("blobs", "readwrite", (s) => s.clear());
  },
};

export function newId() {
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 8);
}
