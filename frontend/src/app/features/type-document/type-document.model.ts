export interface Ref {
  id: string;
  label: string;
}

/** Un type de document tel que renvoyé par l'API. */
export interface TypeDocument {
  id: string;
  code: string;
  typeDeDocument: string;
  description: string;
  workspace: Ref | null;
  planIndexation: Ref | null;
  typeAutorise: string[];
  tailleMaxMo: number;
  /** Conservation (§12.9) : durée en mois, point de départ. */
  dureeConservationMois?: number | null;
  pointDepart?: PointDepart;
  pointDepartIndexCode?: string | null;
  confidentialiteDefaut?: string;
  /** Un type utilisé ne se supprime pas, il se désactive (§12.7). */
  actif?: boolean;
  /** Version en vigueur du plan d'indexation. */
  versionPlan?: number | null;
  /** Règle de workflow du type (§12.8) : prioritaire sur celle des dossiers. */
  regleWorkflow?: Ref | null;
}

/**
 * Re-typologisation d'un lot (§12.7, `POST /type-documents/retypages`) : les
 * documents du type source (tous, ou la sélection) passent au type cible ; la
 * correspondance renomme un champ (code source → code cible), un champ de même
 * code est conservé, un champ sans équivalent est perdu (signalé au rapport).
 */
export interface DemandeRetypage {
  sourceTypeDocumentId: string;
  cibleTypeDocumentId: string;
  correspondance: Record<string, string>;
  /** Vide ou absent : tous les documents vivants du type source. */
  documentIds?: string[];
}

export type StatutRetypage = 'EN_ATTENTE' | 'EN_COURS' | 'TERMINE' | 'ECHEC';

/** Une ligne du rapport : un document traité. */
export interface LigneRetypage {
  documentId: string;
  nom?: string;
  resultat: 'SUCCES' | 'ECHEC' | string;
  motif?: string;
  champsPerdus?: string[];
}

/** Travail de re-typologisation (traitement de fond), suivi par `GET /retypages/{id}`. */
export interface JobRetypage {
  id: string;
  sourceTypeDocumentId: string;
  cibleTypeDocumentId: string;
  correspondance: Record<string, string>;
  statut: StatutRetypage;
  total: number;
  traites: number;
  reussis: number;
  echecs: number;
  rapport: LigneRetypage[];
  creeLe: string;
  debutLe?: string | null;
  finLe?: string | null;
}

export const LIBELLES_STATUT_RETYPAGE: Record<StatutRetypage, string> = {
  EN_ATTENTE: 'En attente',
  EN_COURS: 'En cours',
  TERMINE: 'Terminé',
  ECHEC: 'En échec',
};

export type PointDepart = 'DATE_DOCUMENT' | 'DATE_DEPOT' | 'METADONNEE';

export const POINTS_DEPART: { valeur: PointDepart; libelle: string }[] = [
  { valeur: 'DATE_DOCUMENT', libelle: 'Date du document' },
  { valeur: 'DATE_DEPOT', libelle: 'Date de dépôt' },
  { valeur: 'METADONNEE', libelle: 'Une date du plan d\'indexation' },
];

/** Corps envoyé pour créer / modifier un type de document. */
export interface TypeDocumentRequest {
  /** Vide : généré à partir du libellé à la création, gardé à la modification. */
  code: string;
  typeDeDocument: string;
  description: string;
  /** Null : le type vaut pour tous les dossiers (évolution du 14/12/2026). */
  workspaceId: string | null;
  planIndexationId?: string | null;
  typeAutorise: string[];
  tailleMaxMo: number;
  dureeConservationMois?: number | null;
  pointDepart?: PointDepart;
  pointDepartIndexCode?: string | null;
  confidentialiteDefaut?: string | null;
}

export interface PageResult<T> {
  content: T[];
  total: number;
  page: number;
  size: number;
  totalPages: number;
}

export interface SelectOption {
  id: string;
  name: string;
  /** Nom du plan d'indexation, ou null : un type sans plan ne porte aucun index. */
  plan?: string | null;
  /** Extensions acceptées, en minuscules. Vide = le type n'impose rien. */
  formats?: string[];
  /** ZIP, images ou vidéos seulement : fichiers rangés tels quels, ni lus ni indexés. */
  telQuel?: boolean;
  /** Taille maximale d'un fichier de ce type, en mégaoctets. */
  tailleMaxMo?: number;
  /**
   * Le plan compose le nom du document depuis les index (charte « Auto »).
   * Le nom saisi au dépôt serait alors remplacé à la confirmation de
   * l'indexation : le formulaire n'a pas à le demander.
   */
  charteAuto?: boolean;
  /**
   * Dossier du type (évolution du 14/12/2026) : proposé par défaut au dépôt ;
   * null = le type vaut pour tous les dossiers, le dossier est alors à choisir.
   */
  dossierId?: string | null;
  dossier?: string | null;
}

/** Dossier où l'on peut ranger un document d'un type donné (périmètre du type, droit Déposer). */
export interface DossierDepot {
  id: string;
  /** Chemin lisible : « Marchés › 2025 › Marché 12-2025 ». */
  name: string;
  /** Le dossier du type lui-même, proposé par défaut. */
  dossierDuType: boolean;
}

/** Formats de fichier proposés sur un type de document. */
export interface FormatFichier {
  value: string;
  label: string;
  /** Extensions couvertes par un choix groupé, rappelées dans la liste. */
  detail?: string;
}

/**
 * « ZIP », « Image » et « Vidéo » (remarques MMED du 23/12/2026) : fichiers rangés
 * tels quels, sans lecture du contenu. Image et Vidéo valent pour tous leurs formats.
 */
export const FILE_TYPES: FormatFichier[] = [
  { value: 'pdf', label: 'PDF' },
  { value: 'docx', label: 'DOCX' },
  { value: 'doc', label: 'DOC' },
  { value: 'xlsx', label: 'XLSX' },
  { value: 'xls', label: 'XLS' },
  { value: 'zip', label: 'ZIP' },
  { value: 'image', label: 'Image', detail: 'JPG, PNG, TIFF, GIF, BMP, WEBP, HEIC' },
  { value: 'video', label: 'Vidéo', detail: 'MP4, MOV, AVI, MKV, WEBM, WMV, MPG, 3GP' },
];

/** Plafond du serveur par fichier, en Mo (DAT §6.1.5) : aucun type ne peut le dépasser. */
export const TAILLE_PLAFOND_MO = 200;

/** Nom d'un format à l'écran : « PDF », « Image », « Vidéo ». */
export function libelleFormat(format: string): string {
  return FILE_TYPES.find(f => f.value === format)?.label ?? format.toUpperCase();
}
