/** Segment d'extrait : le texte est affiché tel quel, jamais interprété comme du HTML. */
export interface Segment {
  texte: string;
  surligne: boolean;
}

export interface ResultatRecherche {
  documentId: string;
  versionId: string;
  pertinence: number;
  extrait: Segment[];
  nom: string;
  typeDocument: string | null;
  espace: string | null;
  /** Dossier du document : l'écran en affiche le chemin complet. */
  espaceId?: string | null;
  deposeLe: string | null;
  /** ACTIF ou ARCHIVE (badge, §12.6). */
  statutConservation?: 'ACTIF' | 'ARCHIVE' | null;
  /** Canal du dépôt (T-040). */
  canalDepot?: string | null;
  /** Échéance de conservation atteinte (§12.9) : mise en évidence. */
  echeanceDepassee?: boolean;
  /** Date du document (AAAA-MM-JJ), clé de tri DATE_DOCUMENT (§12.7). */
  dateDocument?: string | null;
}

export interface PageResultats {
  resultats: ResultatRecherche[];
  total: number;
  page: number;
  taille: number;
  /** Plus de correspondances que le plafond (5 000) : lire « plus de total », affiner (R32). */
  totalPlafonne?: boolean;
}

export type TriRecherche = 'PERTINENCE' | 'DATE_DOCUMENT' | 'DATE_DEPOT' | 'NOM' | 'TYPE' | 'INDEXATION_RECENTE';

export interface CriteresRecherche {
  q: string;
  tri: TriRecherche;
  typeDocumentId?: string | null;
  workspaceId?: string | null;
  du?: string | null;
  au?: string | null;
  /** Documents archivés : inclus par défaut (§12.6). */
  archives?: 'INCLURE' | 'EXCLURE' | 'SEULEMENT';
  /** Canal du dépôt (T-040) ; tous si absent. */
  canal?: string | null;
  /** Seuls les documents dont l'échéance de conservation est atteinte (§12.9). */
  echeanceDepassee?: boolean;
}

export type StatutOcr = 'EN_ATTENTE_OCR' | 'EN_COURS_OCR' | 'OCR_TERMINE' | 'OCR_ECHEC';

export interface OcrJob {
  id: string;
  documentId: string;
  versionId: string;
  typeMime: string | null;
  langue: string;
  statut: StatutOcr;
  tentatives: number;
  prochaineTentativeLe: string | null;
  motifEchec: string | null;
  nbPages: number | null;
  deposeLe: string;
  termineLe: string | null;
}

export interface ProgressionReindexation {
  etat: 'INACTIVE' | 'EN_COURS' | 'TERMINEE' | 'ECHOUEE';
  total: number;
  traites: number;
  demarreeLe: string | null;
  termineeLe: string | null;
  erreur: string | null;
}

export interface EtatOcr {
  actif: boolean;
  moteurDisponible: boolean;
  languesInstallees: string[];
  langueDefaut: string;
}
