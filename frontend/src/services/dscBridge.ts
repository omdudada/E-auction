export type SignatureMode = 'LOCAL_BRIDGE' | 'AADHAAR_ESIGN' | 'DEV_SIMULATED';

export interface SignedDscPayload {
  signatureMode: 'PKCS7_CMS' | 'AADHAAR_ESIGN' | 'DEV_SIMULATED';
  pkcs7SignatureBase64?: string;
}

interface DscBridgeConfig {
  bridgeWsUrl: string;
  bridgeWssUrl: string;
  sha256Digest?: string;
}

function signViaWebSocket(url: string, requestBody: string): Promise<string> {
  return new Promise((resolve, reject) => {
    let settled = false;
    const ws = new WebSocket(url);
    const timer = window.setTimeout(() => {
      if (!settled) {
        settled = true;
        ws.close();
        reject(new Error(`DSC local bridge timed out at ${url}`));
      }
    }, 10000);

    ws.onopen = () => {
      ws.send(requestBody);
    };

    ws.onmessage = (event) => {
      if (settled) return;
      settled = true;
      window.clearTimeout(timer);
      try {
        const raw = String(event.data ?? '').trim();
        if (raw.startsWith('{')) {
          const parsed = JSON.parse(raw) as {
            signature?: string;
            pkcs7SignatureBase64?: string;
            signatureData?: string;
            error?: string;
          };
          if (parsed.error) {
            reject(new Error(parsed.error));
            ws.close();
            return;
          }
          const sig = parsed.pkcs7SignatureBase64 || parsed.signatureData || parsed.signature;
          if (!sig) {
            reject(new Error('DSC bridge response did not include a PKCS#7 signature'));
            ws.close();
            return;
          }
          resolve(sig);
        } else if (raw.length > 0) {
          resolve(raw);
        } else {
          reject(new Error('Empty response from DSC bridge'));
        }
      } catch (err) {
        reject(err as Error);
      } finally {
        ws.close();
      }
    };

    ws.onerror = () => {
      if (!settled) {
        settled = true;
        window.clearTimeout(timer);
        reject(
          new Error(
            `Could not connect to local Class-3 DSC bridge (${url}). Start eMudhra emSigner / Capricorn Bridge or switch to DEV_SIMULATED for local testing.`,
          ),
        );
      }
    };
  });
}

export async function obtainSignature(
  mode: SignatureMode,
  canonicalPayload: string,
): Promise<SignedDscPayload> {
  if (mode === 'AADHAAR_ESIGN') {
    throw new Error('Aadhaar eSign requires an approved ESP integration (use Class-3 DSC or DEV_SIMULATED).');
  }

  if (mode === 'LOCAL_BRIDGE') {
    const cfgRes = await fetch(`/api/v1/dsc/config?payload=${encodeURIComponent(canonicalPayload)}`);
    const cfg: DscBridgeConfig = cfgRes.ok
      ? await cfgRes.json()
      : { bridgeWsUrl: 'ws://localhost:8080', bridgeWssUrl: 'wss://localhost:8080' };

    const targetUrl = window.location.protocol === 'https:' ? cfg.bridgeWssUrl : cfg.bridgeWsUrl;
    const reqJson = JSON.stringify({
      action: 'SIGN_PKCS7',
      tbsData: canonicalPayload,
      sha256Digest: cfg.sha256Digest,
      encoding: 'BASE64',
    });
    const pkcs7SignatureBase64 = await signViaWebSocket(targetUrl, reqJson);
    return { signatureMode: 'PKCS7_CMS', pkcs7SignatureBase64 };
  }

  return { signatureMode: 'DEV_SIMULATED' };
}
