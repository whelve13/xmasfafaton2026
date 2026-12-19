export const environment = {
  production: true,
  envName: 'Production',
  // Replace with your Render backend & Keycloak service URLs before deploying to Cloudflare Pages
  apiUrl: 'https://volunteer-be-rs60.onrender.com/api',
  graphqlPublicUrl: 'https://volunteer-be-rs60.onrender.com/graphql/public',
  graphqlUrl: 'https://volunteer-be-rs60.onrender.com/graphql',
  apkDownloadUrl: 'https://github.com/LiviuTurcan/xmasfafaton2026/releases/latest/download/volunteer-app.apk',
  keycloak: {
    url: 'https://volunteer-kc.onrender.com',
    realm: 'volunteer',
    clientId: 'volunteer-fe'
  }
};
