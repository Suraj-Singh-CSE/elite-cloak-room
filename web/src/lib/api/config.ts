import { parseApiUrl } from "./api-url";

/**
 * The API's origin, such as "https://api.elitecloakroom.com". NEXT_PUBLIC_API_URL is written into
 * the build (next.config.ts checks it there), so changing it needs a new build.
 */
export const apiOrigin: string = parseApiUrl(process.env.NEXT_PUBLIC_API_URL);
