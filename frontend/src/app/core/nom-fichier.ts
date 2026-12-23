/**
 * Nom de fichier annoncé par le serveur (`Content-Disposition`, RFC 6266) :
 * la forme UTF-8 l'emporte sur la forme ASCII. Null s'il n'en donne pas.
 */
export function nomDepuisEntete(entete: string | null): string | null {
  if (!entete) return null;
  const utf8 = /filename\*=UTF-8''([^;]+)/i.exec(entete);
  if (utf8) return decodeURIComponent(utf8[1]);
  const simple = /filename="?([^";]+)"?/i.exec(entete);
  return simple ? simple[1] : null;
}
