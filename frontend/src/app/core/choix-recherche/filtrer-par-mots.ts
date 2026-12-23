/** Minuscules sans accents : « Marchés » se trouve en tapant « marches ». */
export function sansAccents(texte: string): string {
  return texte.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase();
}

/**
 * Éléments dont le libellé contient tous les mots tapés, dans n'importe quel
 * ordre, sans tenir compte des accents ni des majuscules. Texte vide : toute la
 * liste.
 */
export function filtrerParMots<T>(liste: T[], texte: string, libelle: (e: T) => string): T[] {
  const mots = sansAccents(texte).split(/\s+/).filter(Boolean);
  if (!mots.length) return liste;
  return liste.filter(e => {
    const l = sansAccents(libelle(e));
    return mots.every(m => l.includes(m));
  });
}
