# Connect to Android through your own web address

Most people should use the Receptor address the app sets up for them. This guide is for people who already run their own servers and want requests to reach their phone without passing through ours. You need to be comfortable with a command line, [DNS](https://developer.mozilla.org/en-US/docs/Glossary/DNS) and [HTTPS](https://developer.mozilla.org/en-US/docs/Glossary/HTTPS).

If your AI app runs on one of your own computers, you don't need any of this. Install [Tailscale](https://tailscale.com/docs/concepts/what-is-tailscale) on the phone and the computer, and choose **Tailscale** under **Other ways to connect** in Receptor. AI apps that run in the cloud, such as Claude on the web, can't reach a Tailscale address, so they need a public one.

You don't need a Receptor account for either. This page calls the AI app you connect an *agent*.

## Before you start

Use a computer you trust that can reach your phone over Tailscale. Keep it running. Choose one setup below. Replace the placeholders, including the angle brackets.

- `<phone-ip>` is the phone’s Tailscale IPv4 address. Restrict access to TCP port 8978 to the forwarding computer with your tailnet policy.
- `<public-host>` is the fixed public DNS name for this phone. Use lowercase, without a port or path. Give the phone its own name.
- Only forward to `http://<phone-ip>:8978`. Tailscale encrypts this hop. Never forward a router port straight to the phone or publish the private port 8977.
- Whoever terminates HTTPS can read requests, replies and credentials and act as a connected agent. Choose a provider you trust. Disable request capture, caching and logs of headers, bodies and query strings. Limit abusive traffic at the public edge.

Keep the public Host header intact. The phone checks it exactly and ignores forwarding headers. Forward the whole site so discovery, sign-in, token renewal and streaming replies work.

## Caddy over Tailscale

Point the public name at a computer running [Caddy](https://caddyserver.com/docs/caddyfile/directives/reverse_proxy). Allow incoming TCP ports 80 and 443 on that computer for HTTPS setup. Use this Caddyfile and start or reload Caddy.

```caddyfile
<public-host> {
    reverse_proxy http://<phone-ip>:8978
}
```

## Tailscale Funnel on another computer

Use the forwarding computer’s full Tailscale DNS name as `<public-host>`. Enable [Funnel](https://tailscale.com/docs/reference/tailscale-cli/funnel) for that computer. Run Caddy there with this local-only forwarder.

```caddyfile
http://<public-host>:8080 {
    bind 127.0.0.1
    reverse_proxy http://<phone-ip>:8978
}
```

Publish the forwarder on the default HTTPS port.

```sh
tailscale funnel --bg 8080
tailscale funnel status
```

Use the HTTPS name shown in the output. Leave off the trailing slash. Keep the forwarder running.

## Named Cloudflare Tunnel

Use a domain in your Cloudflare account. On the forwarding computer, [create a named tunnel](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/do-more-with-tunnels/local-management/create-local-tunnel/) with `cloudflared`.

```sh
cloudflared tunnel login
cloudflared tunnel create <tunnel-name>
cloudflared tunnel route dns <tunnel-name> <public-host>
```

Save this as `config.yml`. Use the ID and absolute credentials file path from the create command. Keep the file with credentials private.

```yaml
tunnel: <tunnel-id>
credentials-file: <credentials-file>
ingress:
  - hostname: <public-host>
    service: http://<phone-ip>:8978
    originRequest:
      httpHostHeader: <public-host>
  - service: http_status:404
```

```sh
cloudflared tunnel --config config.yml run <tunnel-name>
```

## ngrok with a fixed domain

Choose a fixed domain in your ngrok account. Configure the [ngrok agent](https://ngrok.com/docs/gateway/agent/cli) on the forwarding computer. Run it with request inspection off.

```sh
ngrok http http://<phone-ip>:8978 --url https://<public-host> --inspect=false
```

## Check and connect

On the Receptor sign-in screen, tap **Other ways to connect**. You can also tap **See all** beside **Agents** on the home screen. In **Connections**, tap **Other ways to connect** under **How they reach it**.

1. Choose **Your own web address**. Enter `https://<public-host>`, tap **Save address** and confirm with your fingerprint.
2. Tap **Check this address**. The phone sends a fresh challenge through the public address. A different phone or a cached page cannot pass the check.
3. Give your agent `https://<public-host>/mcp`. Keep the address screen open while you sign in. Approve only the request you started.
4. If the app cannot sign in, choose **Create access key**. Use a separate key for each agent. Check the mode and expiry and confirm with your fingerprint. Copy the key once into the app’s secret store. Send it only in `Authorization: Bearer <access-key>`. Never put it in a URL or send it to the token endpoint or relay.

Keys start at Read only for 90 days. You can narrow access later. To raise the original limit, revoke the key and make another. Full access is unavailable. Use the agent’s entry in Connections to pause or disconnect it. Changing or removing the address signs out its agents and invalidates their keys.

## If the check fails

| What happened | What to check |
| --- | --- |
| Name not found | Check the spelling and public DNS record. |
| Secure connection failed | Check the certificate, its chain and the name it covers. |
| Address leads somewhere else | Check the Host header, phone IP, forwarding rules and caches. |
| No answer | Check that the phone, forwarding computer, Tailscale and tunnel are running. Check the tailnet policy and try again after a minute. |

To turn off public access, remove the address on the phone and stop its proxy or tunnel.
