import { QRCodeSVG } from "qrcode.react";

export function TotpSetup({ uri }: { uri: string }) {
  const setup = new URL(uri);
  const secret = setup.searchParams.get("secret");
  return (
    <div className="grid gap-3 text-sm leading-6">
      <p>Adicione o Teraploy ao seu autenticador escaneando o QR code.</p>
      <QRCodeSVG
        value={uri}
        title="QR code para cadastrar o Teraploy no autenticador"
        role="img"
        size={184}
        marginSize={4}
        className="mx-auto h-auto max-w-full rounded-md border border-border"
      />
      <p>Para cadastrar manualmente, copie a chave abaixo.</p>
      <code className="select-all rounded-md border border-border bg-card p-3 font-mono break-all">
        {secret}
      </code>
      <p className="text-muted-foreground">
        Digite os seis dígitos que aparecem no autenticador. O código muda a cada 30 segundos.
      </p>
    </div>
  );
}
