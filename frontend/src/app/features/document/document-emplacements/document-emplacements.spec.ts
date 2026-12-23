import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatIconRegistry } from '@angular/material/icon';
import { By, DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { API_BASE } from '../../../core/api';
import { ChoixRecherche, libelleOption } from '../../../core/choix-recherche/choix-recherche';
import { GED_ICONS } from '../../../core/ged-icons';
import { DocumentItem } from '../document.model';
import { DocumentEmplacements } from './document-emplacements';

/** ANO-F-014 : déplacer un document vers un dossier choisi, ajouter ou retirer un rattachement. */
describe('DocumentEmplacements', () => {
  let serveur: HttpTestingController;

  function doc(modif: Partial<DocumentItem> = {}): DocumentItem {
    return {
      id: 'd1', name: 'Facture', workspace: { id: 'w1', label: 'Achats' }, typeDocument: null, fileName: 'f.pdf',
      extension: 'pdf', sizeKo: 1, sizeLabel: '1 Ko', expirationDate: null, active: true, verrouille: false,
      chemin: '', createdBy: null, etiquettes: [], versions: [], createdAt: '2026-09-30T10:00:00Z',
      permissions: ['CONSULTER', 'MODIFIER', 'DEPLACER'], rattachements: [{ id: 'w2', label: 'Comptabilité' }],
      ...modif,
    };
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DocumentEmplacements],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations()],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
  });

  async function ouvrir(d: DocumentItem, lectureSeule = false): Promise<ComponentFixture<DocumentEmplacements>> {
    const f = TestBed.createComponent(DocumentEmplacements);
    f.componentRef.setInput('doc', d);
    f.componentRef.setInput('lectureSeule', lectureSeule);
    f.detectChanges();
    serveur.expectOne(`${API_BASE}/workspaces/for-select`).flush([
      { id: 'w1', name: 'Achats' }, { id: 'w2', name: 'Comptabilité', chemin: 'Finances › Comptabilité' },
      { id: 'w3', name: 'Archives 2026', chemin: 'Finances › Archives 2026' },
    ]);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  /** Le champ de recherche « destination » ou « rattachement ». */
  function choix(f: ComponentFixture<DocumentEmplacements>, nom: string): ChoixRecherche {
    return f.debugElement.query(By.css(`app-choix-recherche.${nom}`)).componentInstance;
  }

  /** Dossiers proposés, par leur libellé affiché. */
  function proposes(f: ComponentFixture<DocumentEmplacements>, nom: string): string[] {
    return choix(f, nom).options().map(libelleOption);
  }

  function choisir(f: ComponentFixture<DocumentEmplacements>, nom: string, libelle: string): void {
    choix(f, nom).valeur.set(choix(f, nom).options().find(o => libelleOption(o) === libelle)!.id);
    f.detectChanges();
  }

  it('déplace le document vers un dossier choisi (PATCH /documents/{id}/emplacement)', async () => {
    const f = await ouvrir(doc());
    let recharge = 0;
    f.componentInstance.modifie.subscribe(() => recharge++);
    // Chemin complet (remarque MMED du 23/12/2026) ; pas le dossier actuel.
    expect(proposes(f, 'destination')).toEqual(['Finances › Comptabilité', 'Finances › Archives 2026']);
    expect((f.nativeElement.querySelector('button.deplacer') as HTMLButtonElement).disabled).toBe(true);

    choisir(f, 'destination', 'Finances › Archives 2026');
    (f.nativeElement.querySelector('button.deplacer') as HTMLButtonElement).click();
    const req = serveur.expectOne(r => r.method === 'PATCH' && r.url === `${API_BASE}/documents/d1/emplacement`);
    expect(req.request.body).toEqual({ noeudId: 'w3' });
    req.flush(doc({ workspace: { id: 'w3', label: 'Archives 2026' } }));
    expect(recharge).toBe(1);
  });

  it('rattache à un dossier de plus et retire un rattachement', async () => {
    const f = await ouvrir(doc());
    // Ni le principal, ni un dossier déjà rattaché.
    expect(proposes(f, 'rattachement')).toEqual(['Finances › Archives 2026']);

    choisir(f, 'rattachement', 'Finances › Archives 2026');
    (f.nativeElement.querySelector('button.rattacher') as HTMLButtonElement).click();
    const post = serveur.expectOne(r => r.method === 'POST' && r.url === `${API_BASE}/documents/d1/rattachements`);
    expect(post.request.body).toEqual({ noeudId: 'w3' });
    post.flush(doc());

    (f.nativeElement.querySelector('button.detacher') as HTMLButtonElement).click();
    serveur.expectOne(r => r.method === 'DELETE' && r.url === `${API_BASE}/documents/d1/rattachements/w2`)
      .flush(null, { status: 204, statusText: 'No Content' });
  });

  it('dossier principal et rattachements affichés par leur chemin complet ; le nom seul hors de la liste', async () => {
    const f = await ouvrir(doc({ workspace: { id: 'w3', label: 'Archives 2026' },
      rattachements: [{ id: 'w2', label: 'Comptabilité' }, { id: 'w9', label: 'Dossier non listé' }] }));
    expect(f.nativeElement.querySelector('.principal').textContent).toBe('Finances › Archives 2026');
    expect(Array.from(f.nativeElement.querySelectorAll('.liste li > span') as NodeListOf<HTMLElement>)
      .map(e => e.textContent)).toEqual(['Finances › Comptabilité', 'Dossier non listé']);
  });

  it("sans Déplacer ni Modifier, ou document figé, n'offre aucune action", async () => {
    const lecteur = await ouvrir(doc({ permissions: ['CONSULTER'] }));
    expect(lecteur.nativeElement.querySelector('button.deplacer')).toBeNull();
    expect(lecteur.nativeElement.querySelector('button.rattacher')).toBeNull();
    expect(lecteur.nativeElement.querySelector('button.detacher')).toBeNull();
    expect(lecteur.nativeElement.textContent).toContain('Comptabilité');

    const fige = await ouvrir(doc(), true);
    expect(fige.nativeElement.querySelector('button.deplacer')).toBeNull();
    expect(fige.nativeElement.querySelector('button.rattacher')).toBeNull();
  });

  /* ANO-F-027 : ranger dans l'espace d'échange avec la seule permission Déposer (D12). */

  const MEMBRE = ['CONSULTER', 'DEPOSER'];

  /** Arbre : un espace d'échange (w1, dossiers w4, w5 ; w6 de passage) et un espace métier (w2, w3). */
  const ARBRE = [
    { id: 'w1', name: 'Partage', status: 'ACTIF', parentId: null, children: [
      { id: 'w4', name: 'Contrats', status: 'ACTIF', parentId: 'w1', children: [
        { id: 'w5', name: '2026', status: 'ACTIF', parentId: 'w4', children: [] },
      ] },
      { id: 'w6', name: 'Réservé', status: null, parentId: 'w1', passage: true, children: [] },
    ] },
    { id: 'w2', name: 'Comptabilité', status: 'ACTIF', parentId: null, children: [
      { id: 'w3', name: 'Archives 2026', status: 'ACTIF', parentId: 'w2', children: [] },
    ] },
  ];

  it("membre d'un espace d'échange (Déposer) : « Déplacer » vers les seuls dossiers de cet espace", async () => {
    const f = await ouvrir(doc({ workspace: { id: 'w4', label: 'Contrats' }, permissions: MEMBRE, rattachements: [] }));
    serveur.expectOne(`${API_BASE}/workspaces/w4`).flush({ id: 'w4', name: 'Contrats', usageEspace: 'ECHANGE' });
    serveur.expectOne(`${API_BASE}/workspaces/tree`).flush(ARBRE);
    f.detectChanges();

    // Ni le dossier actuel, ni un nœud de passage, ni un dossier d'un autre espace.
    expect(proposes(f, 'destination')).toEqual(['Partage', 'Partage / Contrats / 2026']);
    // Sans Modifier : ni rattachement.
    expect(f.nativeElement.querySelector('button.rattacher')).toBeNull();

    choisir(f, 'destination', 'Partage / Contrats / 2026');
    (f.nativeElement.querySelector('button.deplacer') as HTMLButtonElement).click();
    const req = serveur.expectOne(r => r.method === 'PATCH' && r.url === `${API_BASE}/documents/d1/emplacement`);
    expect(req.request.body).toEqual({ noeudId: 'w5' });
    req.flush(doc({ workspace: { id: 'w5', label: '2026' }, permissions: MEMBRE }));
  });

  it("Déposer dans un espace métier : pas de « Déplacer » (le serveur exige Déplacer)", async () => {
    const f = await ouvrir(doc({ workspace: { id: 'w3', label: 'Archives 2026' }, permissions: MEMBRE }));
    serveur.expectOne(`${API_BASE}/workspaces/w3`).flush({ id: 'w3', name: 'Archives 2026', usageEspace: 'METIER' });
    serveur.expectNone(`${API_BASE}/workspaces/tree`);
    f.detectChanges();
    expect(f.nativeElement.querySelector('button.deplacer')).toBeNull();
  });
});
