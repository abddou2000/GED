import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ChangeDetectorRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog, MatDialogConfig, MatDialogRef } from '@angular/material/dialog';
import { MatIconRegistry } from '@angular/material/icon';
import { By, DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { API_BASE } from '../../../core/api';
import { AuthService } from '../../../core/auth.service';
import { ChoixRecherche } from '../../../core/choix-recherche/choix-recherche';
import { GED_ICONS } from '../../../core/ged-icons';
import { ApercuDocument } from '../apercu-document/apercu-document';
import { DocumentItem } from '../document.model';
import { NotifyService } from '../../../core/notify.service';
import { IssueDepot } from '../document-upload/document-upload';
import { DocumentList } from './document-list';

/** Liste des documents : issue « à indexer » (ANO-F-005), date du document (ANO-F-006). */
describe('DocumentList', () => {
  let serveur: HttpTestingController;

  const DOC: DocumentItem = {
    id: 'd1', name: 'Facture', workspace: null, typeDocument: null, fileName: 'facture.pdf', extension: 'pdf',
    sizeKo: 1, sizeLabel: '1 Ko', expirationDate: null, active: true, verrouille: false, chemin: '',
    createdBy: null, etiquettes: [], versions: [], createdAt: '2026-09-30T10:00:00Z',
    statutIndexation: 'A_INDEXER', dateDocument: '2026-03-12',
  };

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [DocumentList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations()],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
  });

  function ouvrir(): ComponentFixture<DocumentList> {
    const f = TestBed.createComponent(DocumentList);
    f.detectChanges();
    serveur.expectOne(r => r.url === `${API_BASE}/documents`)
      .flush({ content: [DOC], total: 1, page: 0, size: 10, totalPages: 1 });
    f.detectChanges();
    return f;
  }

  it('ANO-F-005 : signale un document « à indexer » et mène à sa fiche', () => {
    const badge = ouvrir().nativeElement.querySelector('.badge-a-indexer') as HTMLAnchorElement;
    expect(badge?.textContent).toContain('À indexer');
    expect(badge.getAttribute('href')).toBe('/televerser/d1');
  });

  it("ANO-F-017 : signale l'état OCR (en attente, en échec) dans la liste", () => {
    const f = TestBed.createComponent(DocumentList);
    f.detectChanges();
    serveur.expectOne(r => r.url === `${API_BASE}/documents`).flush({ content: [
      { ...DOC, id: 'a', statutIndexation: 'INDEXE', statutOcr: 'EN_ATTENTE_OCR' },
      { ...DOC, id: 'b', statutIndexation: 'INDEXE', statutOcr: 'OCR_ECHEC' },
      { ...DOC, id: 'c', statutIndexation: 'INDEXE', statutOcr: 'OCR_TERMINE' },
    ], total: 3, page: 0, size: 10, totalPages: 1 });
    f.detectChanges();
    const badges = Array.from(f.nativeElement.querySelectorAll('.badge-ocr') as NodeListOf<HTMLElement>);
    expect(badges.map(b => b.textContent?.trim())).toEqual(['OCR en attente', 'OCR en échec']);
    expect(badges[1].classList).toContain('echec');
  });

  it("ANO-F-023 : la corbeille s'appelle « Corbeille », pas « Archive » (l'archivage est autre chose, D10)", () => {
    const el: HTMLElement = ouvrir().nativeElement;
    const bouton = el.querySelector('button.corbeille') as HTMLButtonElement;
    expect(bouton.textContent?.trim()).toBe('Corbeille');
    expect(Array.from(el.querySelectorAll('button')).some(b => b.textContent?.trim() === 'Archive')).toBe(false);
  });

  it('ANO-F-006 : affiche la date du document et trie la liste sur elle (sortBy=dateDocument)', () => {
    const f = ouvrir();
    const el: HTMLElement = f.nativeElement;
    const entete = Array.from(el.querySelectorAll('th')).find(th => th.textContent?.includes('Date du document'));
    expect(entete).toBeTruthy();
    expect(el.querySelector('td.mat-column-dateDocument')?.textContent).toContain('12/03/2026');

    (entete!.querySelector('.mat-sort-header-container') as HTMLElement ?? entete!).click();
    f.detectChanges();
    const req = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
    expect(req.request.params.get('sortBy')).toBe('dateDocument');
    req.flush({ content: [DOC], total: 1, page: 0, size: 10, totalPages: 1 });
  });

  function connecte(roles: string[], permissions: string[]): void {
    TestBed.inject(AuthService).utilisateur.set({
      id: 'u1', identifiant: 'qa2dg', employeId: 'e1', fullName: 'Direction', email: null, direction: null,
      roles, permissions,
    });
  }

  /** Coche le document : la sélection n'est pas un signal, la vue est marquée à revoir. */
  function selectionner(f: ComponentFixture<DocumentList>): void {
    f.componentInstance.selection.select(DOC);
    f.componentRef.injector.get(ChangeDetectorRef).markForCheck();
    f.detectChanges();
  }

  function libellesBoutons(el: HTMLElement): string[] {
    return Array.from(el.querySelectorAll('button')).map(b => b.getAttribute('aria-label') ?? b.textContent?.trim() ?? '');
  }

  it('ANO-F-002 : la Direction Générale (sans Supprimer) ne voit « Supprimer » ni sur la ligne ni sur la sélection', () => {
    connecte(['DIRECTION_GENERALE'], ['CONSULTER', 'CONSULTER_AUDIT', 'DEPOSER', 'DIFFUSER', 'MODIFIER', 'VALIDER',
      'VOIR_CONFIDENTIEL', 'VOIR_PRIVE']);
    const f = ouvrir();
    const el: HTMLElement = f.nativeElement;
    expect(libellesBoutons(el)).not.toContain('Supprimer');
    expect(libellesBoutons(el)).toContain('Ouvrir la fiche');
    selectionner(f);
    expect(el.querySelector('button.bulk')).toBeNull();
  });

  it('ANO-F-002 : qui détient Supprimer garde « Supprimer », ligne et sélection', () => {
    connecte(['AGENT_ARCHIVE'], ['CONSULTER', 'DEPOSER', 'SUPPRIMER', 'PURGER']);
    const f = ouvrir();
    const el: HTMLElement = f.nativeElement;
    expect(libellesBoutons(el)).toContain('Supprimer');
    selectionner(f);
    expect((el.querySelector('button.bulk') as HTMLButtonElement)?.textContent).toContain('Supprimer (1)');
  });

  /* Remarques MMED du 23/12/2026 : « il n'y a pas de filtre, c'est très difficile de trouver un document ». */
  describe('filtres', () => {
    const page = (content: DocumentItem[]) => ({ content, total: content.length, page: 0, size: 10, totalPages: 1 });

    async function stable(f: ComponentFixture<DocumentList>): Promise<void> {
      f.detectChanges();
      await f.whenStable();
      f.detectChanges();
    }

    /** Écran ouvert dans le routeur, listes de choix servies. */
    async function ecran(url = '/televerser'): Promise<{ f: ComponentFixture<DocumentList>; routeur: Router }> {
      const harnais = await RouterTestingHarness.create();
      const instance = await harnais.navigateByUrl(url, DocumentList);
      const f = harnais.fixture as unknown as ComponentFixture<DocumentList>;
      serveur.expectOne(r => r.url === `${API_BASE}/documents`).flush(page([DOC]));
      serveur.expectOne(`${API_BASE}/type-documents/for-select`).flush([{ id: 't1', name: 'CPS' }, { id: 't2', name: 'RC' }]);
      serveur.expectOne(`${API_BASE}/workspaces/for-select`).flush([
        { id: 'a25', name: '2025', chemin: "Appels d'offres › 2025" }, { id: 'm25', name: '2025', chemin: 'Marchés › 2025' }]);
      serveur.expectOne(r => r.url === `${API_BASE}/employes`).flush([
        { id: 'e1', firstName: 'Sara', lastName: 'Bennani', fullName: 'Sara Bennani', utilisateurId: 'u1' },
        { id: 'e2', firstName: 'Sans', lastName: 'Compte', fullName: 'Sans Compte', utilisateurId: null }]);
      void instance;
      await stable(f);
      return { f, routeur: TestBed.inject(Router) };
    }

    beforeEach(() => TestBed.inject(Router).resetConfig([{ path: 'televerser', component: DocumentList }]));

    const choix = (f: ComponentFixture<unknown>, classe: string) =>
      f.debugElement.query(By.css(`app-choix-recherche.${classe}`)).componentInstance as ChoixRecherche;

    it('propose les types, les dossiers par leur chemin et les personnes qui ont un compte', async () => {
      const { f } = await ecran();
      expect(choix(f, 'f-type').options().map(o => o.name)).toEqual(['CPS', 'RC']);
      expect(choix(f, 'f-dossier').options().map(o => o.chemin)).toEqual(["Appels d'offres › 2025", 'Marchés › 2025']);
      expect(choix(f, 'f-createur').options()).toEqual([{ id: 'u1', name: 'Sara Bennani' }]);
      expect(f.nativeElement.querySelector('.effacer-filtres')).toBeNull();
    });

    it('colonne « Espace de travail » : le dossier et où il se trouve, deux « 2025 » se distinguent', async () => {
      const { f, routeur } = await ecran();
      await routeur.navigateByUrl('/televerser?type=t1');
      await stable(f);
      serveur.expectOne(r => r.url === `${API_BASE}/documents`).flush(page([
        { ...DOC, id: 'd1', workspace: { id: 'a25', label: '2025' } },
        { ...DOC, id: 'd2', workspace: { id: 'm25', label: '2025' } },
        { ...DOC, id: 'd3', workspace: { id: 'x', label: 'Hors de vos droits' } }]));
      await stable(f);
      const cellules = [...(f.nativeElement as HTMLElement).querySelectorAll('td.mat-column-workspace app-chemin-dossier')];
      expect(cellules.map(c => [...c.children].map(x => x.textContent)))
        .toEqual([['2025', "Appels d'offres"], ['2025', 'Marchés'], ['Hors de vos droits']]);
    });

    it("chaque filtre part au serveur, s'ajoute aux autres, et l'URL les porte", async () => {
      const { f, routeur } = await ecran();
      choix(f, 'f-type').valeur.set('t1');
      await stable(f);
      let p = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
      expect(p.request.params.get('typeDocumentId')).toBe('t1');
      expect(p.request.params.has('workspaceId')).toBe(false);
      p.flush(page([DOC]));

      choix(f, 'f-dossier').valeur.set('a25');
      await stable(f);
      p = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
      expect(p.request.params.get('typeDocumentId')).toBe('t1');
      expect(p.request.params.get('workspaceId')).toBe('a25');
      expect(p.request.params.get('sousDossiers')).toBe('true');   // le dossier et tout ce qu'il contient
      p.flush(page([DOC]));

      const du = f.nativeElement.querySelector('input.f-du') as HTMLInputElement;
      du.value = '2025-03-01';
      du.dispatchEvent(new Event('change'));
      await stable(f);
      p = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
      expect(p.request.params.get('dateDocumentDu')).toBe('2025-03-01');
      p.flush(page([DOC]));

      choix(f, 'f-createur').valeur.set('u1');
      await stable(f);
      p = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
      expect(p.request.params.get('deposantUtilisateurId')).toBe('u1');
      p.flush(page([]));
      await stable(f);
      expect(routeur.url).toBe('/televerser?type=t1&dossier=a25&du=2025-03-01&createur=u1');
      expect(f.nativeElement.querySelector('.effacer-filtres').textContent).toContain('Effacer (4)');
      expect(f.nativeElement.textContent).toContain('Aucun document ne correspond aux filtres');

      (f.nativeElement.querySelector('.effacer-filtres') as HTMLButtonElement).click();
      await stable(f);
      p = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
      for (const n of ['typeDocumentId', 'workspaceId', 'sousDossiers', 'dateDocumentDu', 'deposantUtilisateurId']) {
        expect(p.request.params.has(n)).toBe(false);
      }
      expect(routeur.url).toBe('/televerser');
      expect(choix(f, 'f-dossier').valeur()).toBeNull();
    });

    it("lien ou retour d'une fiche : les filtres de l'URL sont repris ; la corbeille n'en a pas", async () => {
      const harnais = await RouterTestingHarness.create();
      await harnais.navigateByUrl('/televerser?dossier=m25&au=2025-12-31', DocumentList);
      const p = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
      expect(p.request.params.get('workspaceId')).toBe('m25');
      expect(p.request.params.get('dateDocumentAu')).toBe('2025-12-31');
      p.flush(page([DOC]));

      await harnais.navigateByUrl('/televerser?trashed=1&dossier=m25', DocumentList);
      const c = serveur.expectOne(r => r.url === `${API_BASE}/documents/trashed`);
      expect(c.request.params.has('workspaceId')).toBe(false);
      c.flush(page([]));
      harnais.fixture.detectChanges();
      expect(harnais.routeNativeElement!.querySelector('.filtres')).toBeNull();
    });

    it("« Échéance dépassée » s'ajoute aux filtres sans les effacer", async () => {
      const { f, routeur } = await ecran('/televerser?type=t2');
      const b = [...f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>]
        .find(x => x.textContent?.includes('Échéance dépassée'))!;
      b.click();
      await stable(f);
      const p = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
      expect(p.request.params.get('echeanceDepassee')).toBe('true');
      expect(p.request.params.get('typeDocumentId')).toBe('t2');
      expect(routeur.url).toBe('/televerser?type=t2&echeance=1');
    });

    it('une année en cours de frappe ne filtre pas ; une réponse tardive ne remplace pas la dernière', async () => {
      const { f } = await ecran();
      const c = f.debugElement.query(By.directive(DocumentList)).componentInstance as DocumentList;
      c.filtrerDate('du', '0002-03-01');
      await stable(f);
      serveur.expectNone(r => r.url === `${API_BASE}/documents`);

      c.filtrer({ typeDocumentId: 't1' });
      await stable(f);
      const lente = serveur.expectOne(r => r.url === `${API_BASE}/documents`);
      c.filtrer({ typeDocumentId: 't2' });
      await stable(f);
      serveur.expectOne(r => r.url === `${API_BASE}/documents` && r.params.get('typeDocumentId') === 't2')
        .flush(page([{ ...DOC, id: 'bon', name: 'Bon' }]));
      lente.flush(page([{ ...DOC, id: 'perime', name: 'Périmé' }]));
      expect(c.dataSource.data.map(d => d.id)).toEqual(['bon']);
    });
  });

  it("après un dépôt, le message ne parle d'un circuit de validation que s'il s'en est ouvert un", () => {
    const f = ouvrir();
    const messages: string[] = [];
    const notify = TestBed.inject(NotifyService);
    vi.spyOn(notify, 'success').mockImplementation(m => { messages.push(m); });
    vi.spyOn(notify, 'info').mockImplementation(m => { messages.push(m); });
    const fenetre = vi.spyOn(f.debugElement.injector.get(MatDialog), 'open');
    const deposer = (issue: IssueDepot): string => {
      fenetre.mockReturnValue({ afterClosed: () => of(issue) } as MatDialogRef<unknown>);
      f.componentInstance.upload();
      return messages.at(-1)!;
    };
    expect(deposer({ indexation: 'indexe', circuit: true })).toBe('Document déposé, indexé, et circuit de validation ouvert.');
    for (const indexation of ['indexe', 'sans-plan', 'a-indexer'] as const) {
      expect(deposer({ indexation, circuit: false })).not.toContain('circuit');
      expect(deposer({ indexation, circuit: true })).toContain('circuit de validation ouvert');
    }
  });

  it("l'œil ouvre l'aperçu dans une fenêtre, sans quitter la liste", () => {
    const f = ouvrir();
    const ouvrirFenetre = vi.spyOn(f.debugElement.injector.get(MatDialog), 'open').mockReturnValue({} as MatDialogRef<unknown>);
    (f.nativeElement.querySelector('button.apercu') as HTMLButtonElement).click();
    expect(ouvrirFenetre.mock.calls[0][0]).toBe(ApercuDocument);
    expect((ouvrirFenetre.mock.calls[0][1] as MatDialogConfig).data).toEqual(DOC);
  });
});
