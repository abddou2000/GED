import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatIconRegistry } from '@angular/material/icon';
import { By, DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { API_BASE } from '../../../core/api';
import { ChoixRecherche, libelleOption } from '../../../core/choix-recherche/choix-recherche';
import { GED_ICONS } from '../../../core/ged-icons';
import { ClesApiAdmin } from './cles-api-admin';

/** Portée d'une clé d'API : dossiers choisis par leur chemin complet (remarque MMED du 23/12/2026). */
describe('ClesApiAdmin : portée', () => {
  let serveur: HttpTestingController;
  const CLE = {
    id: 'c1', identifiant: '0123456789abcdef', environnement: 'prod', delegation: false, creeLe: '2026-12-23T10:00:00Z',
    expireLe: '2027-12-23T10:00:00Z', revoqueeLe: null, motifRevocation: null, remplaceeParCleApiId: null,
    derniereUtilisation: null, appelsDuJour: 0, etat: 'ACTIVE', expireBientot: false,
  };
  const DOSSIERS = [
    { id: 'a25', name: '2025', chemin: "Appels d'offres › 2025" }, { id: 'm25', name: '2025', chemin: 'Marchés › 2025' },
  ];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ClesApiAdmin], providers: [provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations()],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
  });

  afterEach(() => serveur.verify());

  async function stable(f: ComponentFixture<ClesApiAdmin>): Promise<void> {
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
  }

  /** Écran ouvert, portée de la clé dépliée. */
  async function ouvrir(portee: unknown[] = []): Promise<ComponentFixture<ClesApiAdmin>> {
    const f = TestBed.createComponent(ClesApiAdmin);
    f.detectChanges();
    serveur.expectOne(`${API_BASE}/applications`).flush([{
      id: 'app1', code: 'essai', nom: 'Essai', description: null, adressesAutorisees: [], quotaMinute: 60, quotaJour: 1000,
      active: true, creeLe: '2026-12-23T10:00:00Z', modifieLe: null, cles: [CLE], clesExpirantBientot: 0,
    }]);
    await stable(f);
    bouton(f, 'Portée').click();
    serveur.expectOne(`${API_BASE}/workspaces/for-select`).flush(DOSSIERS);
    serveur.expectOne(`${API_BASE}/cles-api/c1/portee`).flush(portee);
    await stable(f);
    return f;
  }

  const bouton = (f: ComponentFixture<ClesApiAdmin>, texte: string) =>
    [...(f.nativeElement as HTMLElement).querySelectorAll('button')].find(b => b.textContent?.trim() === texte)!;
  const choix = (f: ComponentFixture<ClesApiAdmin>) =>
    f.debugElement.query(By.directive(ChoixRecherche)).componentInstance as ChoixRecherche;
  const champ = (f: ComponentFixture<ClesApiAdmin>) => f.nativeElement.querySelector('app-choix-recherche input') as HTMLInputElement;
  /** Comme une personne : elle tape, puis clique sur la première ligne proposée. */
  async function choisir(f: ComponentFixture<ClesApiAdmin>, texte: string): Promise<void> {
    champ(f).focus();
    champ(f).dispatchEvent(new Event('focusin'));
    champ(f).value = texte;
    champ(f).dispatchEvent(new Event('input'));
    await stable(f);
    (document.querySelector('.cdk-overlay-container mat-option') as HTMLElement).click();
    await stable(f);
  }
  const lignes = (f: ComponentFixture<ClesApiAdmin>) =>
    [...(f.nativeElement as HTMLElement).querySelectorAll('.ligne-portee .noeud')].map(e => e.textContent);

  it('propose les dossiers par leur chemin, et affiche ainsi ceux de la portée', async () => {
    const f = await ouvrir([{ noeudId: 'a25', noeud: '2025', operations: ['CONSULTATION'] }]);
    expect(lignes(f)).toEqual(["Appels d'offres › 2025"]);
    // Celui qui est déjà dans la portée n'est plus proposé.
    expect(choix(f).options().map(libelleOption)).toEqual(['Marchés › 2025']);
  });

  it('un dossier choisi entre aussitôt dans la portée, le champ se vide, et « Enregistrer » envoie le bon', async () => {
    const f = await ouvrir();
    await choisir(f, 'marches');
    expect(lignes(f)).toEqual(['Marchés › 2025']);
    expect(choix(f).valeur()).toBeNull();
    expect(champ(f).value).toBe('');

    bouton(f, 'Enregistrer la portée').click();
    const put = serveur.expectOne(r => r.method === 'PUT' && r.url === `${API_BASE}/cles-api/c1/portee`);
    expect(put.request.body).toEqual({ portee: [{ noeudId: 'm25', operations: ['CONSULTATION'] }] });
    put.flush([{ noeudId: 'm25', noeud: '2025', operations: ['CONSULTATION'] }]);
    await stable(f);
    expect(lignes(f)).toEqual(['Marchés › 2025']);
  });

  it('« Déplacement » se coche et part avec la portée enregistrée', async () => {
    const f = await ouvrir([{ noeudId: 'a25', noeud: '2025', operations: ['CONSULTATION', 'DEPOT'] }]);
    const cases = [...(f.nativeElement as HTMLElement).querySelectorAll<HTMLLabelElement>('.ligne-portee .ops label')];
    const deplacement = cases.find(l => l.textContent?.trim() === 'Déplacement')!.querySelector('input')!;
    expect(deplacement.checked).toBe(false);
    deplacement.click();
    await stable(f);

    bouton(f, 'Enregistrer la portée').click();
    const put = serveur.expectOne(r => r.method === 'PUT' && r.url === `${API_BASE}/cles-api/c1/portee`);
    const operations = put.request.body.portee[0].operations as string[];
    expect([...operations].sort()).toEqual(['CONSULTATION', 'DEPLACEMENT', 'DEPOT']);
    put.flush([{ noeudId: 'a25', noeud: '2025', operations }]);
    await stable(f);
  });

  it('un dossier retiré de la portée se choisit de nouveau', async () => {
    const f = await ouvrir();
    await choisir(f, 'marches');
    bouton(f, 'Retirer').click();
    await stable(f);
    expect(lignes(f)).toEqual([]);
    expect(choix(f).options()).toHaveLength(2);
    await choisir(f, 'marches');
    expect(lignes(f)).toEqual(['Marchés › 2025']);
  });
});
