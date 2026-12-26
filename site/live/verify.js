// Comprobación de eventos de Nostr (NIP-01) sin dependencias: id (SHA-256) y firma Schnorr (BIP-340, secp256k1).
// La usa /live/ para descartar lo que un relay mande falsificado (WAV-011).
(function () {
  const P = 0xfffffffffffffffffffffffffffffffffffffffffffffffffffffffefffffc2fn;
  const N = 0xfffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141n;
  const G = [0x79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798n, 0x483ada7726a3c4655da4fbfc0e1108a8fd17b448a68554199c47d08ffb10d4b8n];
  const mod = (a, m = P) => { const r = a % m; return r >= 0n ? r : r + m; };
  const pow = (b, e, m = P) => { let r = 1n; b = mod(b, m); while (e > 0n) { if (e & 1n) r = r * b % m; b = b * b % m; e >>= 1n; } return r; };
  const inv = a => pow(a, P - 2n);
  // Puntos en coordenadas jacobianas [X, Y, Z]; Z = 0 es el infinito.
  const INF = [0n, 1n, 0n];
  function dbl([X, Y, Z]) {
    if (Z === 0n || Y === 0n) return INF;
    const S = mod(4n * X * Y * Y), M = mod(3n * X * X), X3 = mod(M * M - 2n * S);
    return [X3, mod(M * (S - X3) - 8n * Y * Y * Y * Y), mod(2n * Y * Z)];
  }
  function add(p, q) {
    if (p[2] === 0n) return q; if (q[2] === 0n) return p;
    const [X1, Y1, Z1] = p, [X2, Y2, Z2] = q;
    const Z1Z1 = mod(Z1 * Z1), Z2Z2 = mod(Z2 * Z2);
    const U1 = mod(X1 * Z2Z2), U2 = mod(X2 * Z1Z1), S1 = mod(Y1 * Z2 * Z2Z2), S2 = mod(Y2 * Z1 * Z1Z1);
    if (U1 === U2) return S1 === S2 ? dbl(p) : INF;
    const H = mod(U2 - U1), R = mod(S2 - S1), HH = mod(H * H), HHH = mod(H * HH), V = mod(U1 * HH);
    const X3 = mod(R * R - HHH - 2n * V);
    return [X3, mod(R * (V - X3) - S1 * HHH), mod(H * Z1 * Z2)];
  }
  function mul(k, pt) { let r = INF, q = pt; while (k > 0n) { if (k & 1n) r = add(r, q); q = dbl(q); k >>= 1n; } return r; }
  function affine([X, Y, Z]) { if (Z === 0n) return null; const zi = inv(Z), zi2 = mod(zi * zi); return [mod(X * zi2), mod(Y * zi2 * zi)]; }
  const big = h => BigInt('0x' + h);
  const bytes = h => Uint8Array.from(h.match(/../g).map(x => parseInt(x, 16)));
  const hexOf = b => [...new Uint8Array(b)].map(x => x.toString(16).padStart(2, '0')).join('');
  const sha = async b => new Uint8Array(await crypto.subtle.digest('SHA-256', b));
  async function tagged(tag, ...parts) {
    const t = await sha(new TextEncoder().encode(tag));
    const all = new Uint8Array(64 + parts.reduce((n, p) => n + p.length, 0));
    all.set(t, 0); all.set(t, 32); let o = 64; for (const p of parts) { all.set(p, o); o += p.length; }
    return sha(all);
  }
  async function schnorr(sigHex, msgHex, pubHex) {
    const x = big(pubHex); if (x >= P) return false;
    const c = mod(x * x * x + 7n), y0 = pow(c, (P + 1n) / 4n); if (mod(y0 * y0) !== c) return false;
    const y = y0 & 1n ? P - y0 : y0;
    const r = big(sigHex.slice(0, 64)), s = big(sigHex.slice(64)); if (r >= P || s >= N) return false;
    const e = mod(big(hexOf(await tagged('BIP0340/challenge', bytes(sigHex.slice(0, 64)), bytes(pubHex), bytes(msgHex)))), N);
    const R = affine(add(mul(s, [G[0], G[1], 1n]), mul(mod(N - e, N), [x, y, 1n])));
    return !!R && (R[1] & 1n) === 0n && R[0] === r;
  }
  const H64 = /^[0-9a-f]{64}$/, H128 = /^[0-9a-f]{128}$/;
  /** ¿id y firma correctos? */
  window.verifyEvent = async function (e) {
    try {
      if (!e || !H64.test(e.id) || !H64.test(e.pubkey) || !H128.test(e.sig) || !Array.isArray(e.tags) || typeof e.content !== 'string') return false;
      const id = hexOf(await sha(new TextEncoder().encode(JSON.stringify([0, e.pubkey, e.created_at, e.kind, e.tags, e.content]))));
      return id === e.id && await schnorr(e.sig, e.id, e.pubkey);
    } catch { return false; }
  };
})();
