import { AuthService } from '../../../core/auth.service';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { MatTableDataSource, MatTableModule } from '@angular/material/table';
import { MatPaginatorModule } from '@angular/material/paginator';
import { MatSortModule, Sort } from '@angular/material/sort';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { FormsModule } from '@angular/forms';
import { SelectionModel } from '@angular/cdk/collections';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { ColumnPicker } from '../../../core/column-picker/column-picker';
import { ColonneDef } from '../../../core/column-prefs.service';
import { formaterDate } from '../../../core/dates';
import { DocumentService, messageErreurTelechargement } from '../document.service';
import { DocumentItem, FiltresDocuments, SANS_FILTRE, etatOcr } from '../document.model';
import { ApercuDocument } from '../apercu-document/apercu-document';
import { TypeDocumentService } from '../../type-document/type-document.service';
import { WorkspaceService } from '../../workspace/workspace.service';
import { EmployeService } from '../../../core/employe.service';
import { ChoixRecherche, OptionChoix } from '../../../core/choix-recherche/choix-recherche';
import { CheminDossier, cheminsParId } from '../../../core/choix-recherche/chemin-dossier';
import { DocumentUpload, IssueDepot } from '../document-upload/document-upload';
import { ConfirmService } from '../../../core/confirm.service';
import { NotifyService } from '../../../core/notify.service';
import { SkeletonTable } from '../../../core/skeleton-table/skeleton-table';
import { SelectionToggle } from '../../../core/selection-toggle/selection-toggle';
import { CycleDeVieService } from '../../cycle-de-vie/cycle-de-vie.service';
import { teinteAvatar, encreAvatar, initialesDe, graineDepuisTexte } from '../../../core/avatar';

import { messageErreur } from '../../../core/probleme';
/**
 * Écran « Téléverser un document » (Phase 1) — dépôt de fichier, liste,
 * téléchargement et corbeille.
 */
@Component({
  selector: 'app-document-list',
  imports: [
    SelectionToggle,
    FormsModule, MatTableModule, MatPaginatorModule, MatSortModule, MatButtonModule,
    MatIconModule, MatCheckboxModule, MatTooltipModule, MatDialogModule, SkeletonTable, ColumnPicker, RouterLink,
    ChoixRecherche, CheminDossier,
  ],
  templateUrl: './document-list.html',
  styleUrl: './document-list.scss',
})
export class DocumentList implements OnInit {
  private cycleDeVie = inject(CycleDeVieService);

  /**
   * Mode selection : les cases a cocher n'apparaissent que lorsqu'on le
   * demande. Sortir du mode vide la selection — laisser des lignes cochees
   * mais invisibles exposerait a une action groupee non voulue.
   */
  readonly modeSelection = signal(false);
  basculerSelection(actif: boolean): void {
    this.modeSelection.set(actif);
    if (!actif) this.selection.clear();
  }
  protected auth = inject(AuthService);

  /**
   * Supprimer et restaurer exigent la permission Supprimer, purger la
   * permission Purger (exercées quelque part : la liste ne porte pas les
   * permissions par document ; le serveur tranche document par document).
   * Sans elles, les boutons sont masqués (ANO-F-002 : la Direction Générale
   * n'a plus les permissions de structuration).
   */
  peutSupprimer(): boolean { return this.auth.peut('SUPPRIMER'); }
  peutPurger(): boolean { return this.auth.peut('PURGER'); }

  private service = inject(DocumentService);
  private typesDocument = inject(TypeDocumentService);
  private espaces = inject(WorkspaceService);
  private employes = inject(EmployeService);
  private dialog = inject(MatDialog);
  private confirm = inject(ConfirmService);
  private notify = inject(NotifyService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);

  dataSource = new MatTableDataSource<DocumentItem>([]);
  selection = new SelectionModel<DocumentItem>(true, []);
  archiveView = signal(false);
  /** Filtre « échéance dépassée » (§12.9), porté par l'URL comme l'archive. */
  echeanceView = signal(false);
  loading = signal(true);
  private derniereDemande = 0;

  // ---- Filtres
  readonly filtres = signal<FiltresDocuments>(SANS_FILTRE);
  readonly nombreFiltres = computed(() => {
    const f = this.filtres();
    return [f.typeDocumentId, f.dossierId, f.du || f.au, f.deposantId].filter(Boolean).length;
  });
  readonly types = signal<OptionChoix[]>([]);
  readonly dossiers = signal<OptionChoix[]>([]);
  /** Chemin complet de chaque dossier visible : la colonne « Espace de travail » dit où il se trouve. */
  readonly chemins = computed(() => cheminsParId(this.dossiers()));
  readonly createurs = signal<OptionChoix[]>([]);
  /**
   * Cle des preferences de colonnes. Reprend le nom d'ecran de l'application
   * d'origine pour qu'un utilisateur passant d'une GED a l'autre retrouve les
   * colonnes qu'il avait masquees.
   */
  readonly ECRAN = 'Upload de document';

  readonly COLONNES: ColonneDef[] = [
    { cle: 'select', libelle: '', toujours: true },
    { cle: 'id', libelle: 'ID', masqueeParDefaut: true },
    { cle: 'name', libelle: 'Nom' },
    { cle: 'size', libelle: 'Taille', masqueeParDefaut: true },
    { cle: 'extension', libelle: 'Extension', masqueeParDefaut: true },
    /* La colonne « Espace de travail » dit deja ou se trouve le dossier. Le
       chemin sur une seule ligne, masque par defaut, reste disponible dans le
       selecteur de colonnes. */
    { cle: 'chemin', libelle: 'Chemin', masqueeParDefaut: true },
    /* Date du document (socle commun) : distincte de la date de dépôt, c'est
       elle que « la recherche et les tris » retiennent (ANO-F-006). */
    { cle: 'dateDocument', libelle: 'Date du document' },
    { cle: 'createdAt', libelle: 'Date de création' },
    { cle: 'createdBy', libelle: 'Créateur' },
    { cle: 'workspace', libelle: 'Espace de travail' },
    { cle: 'type', libelle: 'Type de document' },
    { cle: 'expiration', libelle: "Date d'expiration" },
    { cle: 'echeance', libelle: 'Échéance de conservation', masqueeParDefaut: true },
    { cle: 'etiquettes', libelle: 'Étiquettes' },
    { cle: 'actions', libelle: 'Actions', toujours: true },
  ];
  /**
   * Colonnes visibles au premier affichage. ID, Taille et Extension sont
   * masquees par defaut, comme dans l'original : elles restent disponibles dans
   * le selecteur sans surcharger un tableau deja large.
   */
  colonnesVisibles = signal<string[]>(
    ['select', 'name', 'chemin', 'dateDocument', 'createdAt', 'createdBy', 'workspace', 'type',
     'expiration', 'etiquettes', 'actions']);

  /** Taille de page memorisee entre deux visites, comme l'original. */
  private static readonly CLE_TAILLE = 'upload_documents-pagination';
  taillePage = signal(Number(localStorage.getItem(DocumentList.CLE_TAILLE)) || 10);
  pageCourante = signal(0);
  recherche = signal('');
  total = signal(0);
  triChamp = signal('');
  triSens = signal<'asc' | 'desc'>('desc');
  readonly triDirection = computed<'' | 'asc' | 'desc'>(() =>
    this.triChamp() ? this.triSens() : '');

  ngOnInit(): void {
    // L'archive vit dans l'URL : sans cela, recharger la page ou ouvrir le lien
    // ailleurs ramenait aux documents actifs sans prevenir.
    this.route.queryParamMap.subscribe(q => {
      const archive = q.get('trashed') === '1';
      const echeance = !archive && q.get('echeance') === '1';
      if (archive !== this.archiveView() || echeance !== this.echeanceView()) {
        this.archiveView.set(archive);
        this.echeanceView.set(echeance);
        this.pageCourante.set(0);
      }
      const f: FiltresDocuments = archive ? SANS_FILTRE : {
        typeDocumentId: q.get('type'), dossierId: q.get('dossier'), du: q.get('du') ?? '', au: q.get('au') ?? '',
        deposantId: q.get('createur'),
      };
      if (JSON.stringify(f) !== JSON.stringify(this.filtres())) {
        this.filtres.set(f);
        this.pageCourante.set(0);
      }
      this.load();
    });
    this.typesDocument.forSelect().subscribe({ next: l => this.types.set(l), error: () => this.types.set([]) });
    this.espaces.forSelect().subscribe({ next: l => this.dossiers.set(l), error: () => this.dossiers.set([]) });
    this.employes.personnes().subscribe(l => this.createurs.set(l.map(p => ({ id: p.utilisateurId, name: p.nom }))));
  }

  /** Filtre changé : l'URL le porte, la liste repart de la première page. */
  filtrer(changement: Partial<FiltresDocuments>): void {
    const f = { ...this.filtres(), ...changement };
    if (JSON.stringify(f) === JSON.stringify(this.filtres())) return;
    this.router.navigate([], {
      relativeTo: this.route, queryParamsHandling: 'merge',
      queryParams: { type: f.typeDocumentId, dossier: f.dossierId, du: f.du || null, au: f.au || null, createur: f.deposantId },
    });
  }

  /** Une année en cours de frappe (« 0002 ») est une date valable pour le navigateur : elle attend d'être complète. */
  filtrerDate(borne: 'du' | 'au', valeur: string): void {
    if (valeur && valeur < '1900-01-01') return;
    this.filtrer({ [borne]: valeur });
  }

  effacerFiltres(): void { this.filtrer(SANS_FILTRE); }

  /** Recherche, tri et pagination cote serveur : charger 1000 lignes d'un coup
   *  pour filtrer localement casse des que la base grossit. */
  load(): void {
    this.selection.clear();
    this.loading.set(true);
    const requete = this.archiveView()
      ? this.service.trashed(this.pageCourante(), this.taillePage(), this.recherche(),
                             undefined, this.triChamp(), this.triSens())
      : this.service.list(this.pageCourante(), this.taillePage(), this.recherche(),
                          undefined, this.triChamp(), this.triSens(), this.echeanceView(), this.filtres());
    const demande = ++this.derniereDemande;
    requete.subscribe({
      next: res => {
        // Deux filtres posés coup sur coup : seule la dernière réponse compte.
        if (demande !== this.derniereDemande) return;
        this.dataSource.data = res.content;
        this.total.set(res.total);
        this.loading.set(false);
      },
      error: () => { this.loading.set(false); this.notify.error('Chargement impossible.'); },
    });
  }

  onSort(e: Sort): void {
    this.triChamp.set(e.direction ? e.active : '');
    this.triSens.set(e.direction === 'asc' ? 'asc' : 'desc');
    this.pageCourante.set(0);
    this.load();
  }

  onPage(e: { pageIndex: number; pageSize: number }): void {
    this.pageCourante.set(e.pageIndex);
    if (e.pageSize !== this.taillePage()) {
      this.taillePage.set(e.pageSize);
      localStorage.setItem(DocumentList.CLE_TAILLE, String(e.pageSize));
    }
    this.load();
  }

  /** Ouvre la fiche du document. */
  ouvrir(id: string): void {
    this.router.navigate(['/televerser', id]);
  }

  /** Contenu du document dans une fenêtre, sans quitter la liste. */
  apercu(doc: DocumentItem): void { ApercuDocument.ouvrir(this.dialog, doc); }

  /** Date lisible ; mutualisée pour que tous les écrans lisent pareil. */
  readonly dateCourte = formaterDate;
  /** État OCR signalé dans la liste (ANO-F-017). */
  readonly etatOcr = etatOcr;

  /* Pastille du createur. On n'a que son nom, pas son identifiant : la graine
     est derivee du texte pour que la teinte reste la meme d'un ecran a
     l'autre. */
  readonly initiales = initialesDe;
  teinte(nom: string): string { return teinteAvatar(graineDepuisTexte(nom)); }
  encre(nom: string): string { return encreAvatar(graineDepuisTexte(nom)); }

  /** Vrai si la date d'expiration est deja passee (jour en cours exclu). */
  estPerimee(iso: string | null | undefined): boolean {
    if (!iso) return false;
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return false;
    const aujourdhui = new Date();
    aujourdhui.setHours(0, 0, 0, 0);
    return d.getTime() < aujourdhui.getTime();
  }

  applySearch(v: string): void {
    this.recherche.set((v ?? '').trim());
    this.pageCourante.set(0);
    this.load();
  }

  /** Info-bulle de la pastille « Échéance dépassée ». */
  infoEcheance(d: DocumentItem): string {
    return `Échéance de conservation atteinte le ${this.dateCourte(d.echeanceConservation ?? '')} : `
      + "à examiner par l'Agent d'archive (aucune suppression automatique)";
  }

  /** Bascule le filtre « échéance dépassée » (documents actifs seulement). */
  toggleEcheance(): void {
    this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { echeance: this.echeanceView() ? null : 1 },
      queryParamsHandling: 'merge',
    });
  }

  toggleArchive(): void {
    this.router.navigate([], {
      relativeTo: this.route,
      queryParams: this.archiveView() ? {} : { trashed: 1 },
    });
  }

  /* ---- sélection ---- */
  isAllSelected(): boolean {
    return this.dataSource.data.length > 0 &&
      this.selection.selected.length === this.dataSource.data.length;
  }
  toggleAll(): void {
    this.isAllSelected() ? this.selection.clear() : this.dataSource.data.forEach(r => this.selection.select(r));
  }
  bulk(): void {
    const ids = this.selection.selected.map(d => d.id);
    if (!ids.length) return;
    const restoring = this.archiveView();
    this.confirm.ask({
      title: restoring ? 'Restaurer la sélection' : 'Supprimer la sélection',
      message: `Voulez-vous ${restoring ? 'restaurer' : 'supprimer'} ${ids.length} document(s) ?`,
      confirmLabel: restoring ? 'Restaurer' : 'Supprimer',
      danger: !restoring,
    }).subscribe(ok => {
      if (!ok) return;
      (restoring ? this.service.multipleRestore(ids) : this.service.multipleDelete(ids)).subscribe({
        next: () => { this.load(); this.notify.success(`${ids.length} document(s) ${restoring ? 'restauré(s)' : 'supprimé(s)'}.`); },
        error: () => this.notify.error('Opération impossible.'),
      });
    });
  }

  /* ---- actions ---- */
  upload(): void {
    const ref = this.dialog.open(DocumentUpload, { width: '560px', maxWidth: '95vw', autoFocus: false });
    ref.afterClosed().subscribe((issue: IssueDepot | false | undefined) => {
      if (!issue) return;
      this.load();
      // Un seul message, et qui dit ce qui s'est réellement passé : ni « indexé » pour un
      // document sans index, ni « circuit ouvert » pour un type sans règle de validation.
      const depose = issue.circuit ? 'Document déposé et circuit de validation ouvert' : 'Document déposé';
      if (issue.indexation === 'a-indexer') {
        this.notify.info(`${depose}, mais il reste à indexer : `
          + 'ouvrez sa fiche (pastille « À indexer ») pour saisir ses index.');
      } else if (issue.indexation === 'sans-plan') {
        this.notify.success(`${depose}. Son type n'a pas de plan d'indexation : aucun index à renseigner.`);
      } else {
        this.notify.success(issue.circuit
          ? 'Document déposé, indexé, et circuit de validation ouvert.' : 'Document déposé et indexé.');
      }
    });
  }

  /** Identifiants en cours de téléchargement : un clic répété sur la même ligne
   *  ne doit pas relancer la requête ni enregistrer deux fois le fichier. */
  readonly telechargements = signal(new Set<string>());

  /**
   * Télécharge par `HttpClient` (et non plus `window.open`) : seule cette voie
   * traverse les intercepteurs, donc seule elle porte le jeton — un onglet
   * ouvert sur l'URL brute recevait un 401 et restait blanc.
   */
  download(doc: DocumentItem): void {
    if (this.telechargements().has(doc.id)) return;
    this.telechargements.update(s => new Set(s).add(doc.id));
    const fin = () => this.telechargements.update(s => { const n = new Set(s); n.delete(doc.id); return n; });
    this.service.telechargerEtEnregistrer(doc).subscribe({
      next: fin,
      error: (e: HttpErrorResponse) => {
        fin();
        const msg = messageErreurTelechargement(e);
        if (msg) this.notify.error(msg);
      },
    });
  }

  remove(id: string, name: string): void {
    this.confirm.ask({
      title: 'Supprimer ce document',
      message: `« ${name} » sera déplacé vers la corbeille.`,
      confirmLabel: 'Supprimer',
      danger: true,
    }).subscribe(ok => {
      if (!ok) return;
      this.service.delete(id).subscribe({
        next: () => { this.load(); this.notify.success('Document supprimé.'); },
        error: e => this.notify.error(messageErreur(e, 'Suppression impossible.')),
      });
    });
  }
  /**
   * Purge définitive (§12.5) : depuis la corbeille seulement, jamais
   * automatique. Lignes, clés de chiffrement et fichiers sont détruits ; le
   * journal d'audit est conservé.
   */
  purger(d: DocumentItem): void {
    this.confirm.ask({
      title: 'Purger définitivement',
      message: `« ${d.name} », toutes ses versions et ses fichiers seront détruits sans retour possible.`,
      confirmLabel: 'Purger',
      danger: true,
    }).subscribe(ok => {
      if (!ok) return;
      this.cycleDeVie.purger(d.id).subscribe({
        next: () => { this.load(); this.notify.success('Document purgé définitivement.'); },
        error: err => this.notify.error(err?.error?.message ?? 'Purge impossible.'),
      });
    });
  }

  purgerSelection(): void {
    const ids = this.selection.selected.map(d => d.id);
    if (!ids.length) return;
    this.confirm.ask({
      title: 'Purger définitivement la sélection',
      message: `${ids.length} document(s), leurs versions et leurs fichiers seront détruits sans retour possible.`,
      confirmLabel: 'Purger',
      danger: true,
    }).subscribe(ok => {
      if (!ok) return;
      this.cycleDeVie.purgerPlusieurs(ids).subscribe({
        next: () => { this.load(); this.notify.success(`${ids.length} document(s) purgé(s).`); },
        error: err => this.notify.error(err?.error?.message ?? 'Purge impossible.'),
      });
    });
  }

  restoreOne(id: string): void {
    this.service.restore(id).subscribe({
      next: () => { this.load(); this.notify.success('Document restauré.'); },
      error: () => this.notify.error('Restauration impossible.'),
    });
  }
}
