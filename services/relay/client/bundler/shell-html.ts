export const SHELL_FILE = "dashboard.html";

function getAssetPath(names: string[], shape: RegExp): string {
  const name = names.find((each) => shape.test(each));
  if (name === undefined) throw new Error(`The client build made no file like ${shape}`);
  return `/assets/${name}`;
}

export function buildShellHtml(names: string[]): string {
  return `<!doctype html>
<html lang="en-GB">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Receptor</title>
<link rel="icon" type="image/svg+xml" href="${getAssetPath(names, /^icon-\w+\.svg$/)}">
<script src="${getAssetPath(names, /^theme-\w+\.js$/)}"></script>
<link rel="stylesheet" href="${getAssetPath(names, /^dashboard-\w+\.css$/)}">
<script src="${getAssetPath(names, /^dashboard-\w+\.js$/)}" defer></script>
</head>
<body>
<div id="dashboard"></div>
<noscript><p>This page needs JavaScript.</p></noscript>
</body>
</html>
`;
}
