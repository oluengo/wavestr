// WAV-008: un recibo de zap (kind 9735) solo cuenta si lo firma el servidor Lightning de quien cobra
// (la `nostrPubkey` de su LNURL). Si no se puede saber, no se suma: cualquiera puede publicar un recibo falso.
export interface Checkable { recipient?: string; signer?: string }

export async function onlyGenuine<T extends Checkable>(zaps: T[], serverKey: (recipient: string) => Promise<string | null>): Promise<T[]> {
  const keys = new Map<string, string | null>()
  for (const r of [...new Set(zaps.map(z => z.recipient).filter((x): x is string => !!x))]) {
    try { keys.set(r, await serverKey(r)) } catch { keys.set(r, null) }
  }
  return zaps.filter(z => { const k = z.recipient ? keys.get(z.recipient) : null; return !!k && !!z.signer && k.toLowerCase() === z.signer.toLowerCase() })
}
