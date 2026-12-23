import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatIconRegistry } from '@angular/material/icon';
import { By, DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { API_BASE } from '../../core/api';
import { ChoixRecherche, libelleOption } from '../../core/choix-recherche/choix-recherche';
import { GED_ICONS } from '../../core/ged-icons';
import { DroitsEffectifsAdmin } from './droits-effectifs/droits-effectifs';
import { HabilitationsAdmin } from './habilitations/habilitations';

/**
 * Administration des droits : dossiers choisis et affichés par leur chemin
 * complet (remarque MMED du 23/12/2026). Un droit posé sur le mauvais « 2025 »
 * ouvrirait les mauvais documents.
 */
describe('Administration des droits : dossiers par leur chemin', () => {
  let serveur: HttpTestingController;
  const DOSSIERS = [
    { id: 'a25', name: '2025', chemin: "Appels d'offres › 2025" }, { id: 'm25', name: '2025', chemin: 'Marchés › 2025' },
  ];
  const IDENTITE = { id: 'u1', identifiant: 's.bennani', fullName: 'Sara Bennani', email: null, direction: null, roles: ['Lecteur'] };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations()] });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
  });

  async function stable<T>(f: ComponentFixture<T>): Promise<void> {
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
  }

  /** Écran ouvert, listes servies, « Un espace ou dossier » choisi dans le menu `portee`. */
  async function ouvrir<T>(ecran: Type<T>, habilitations: unknown[] = []): Promise<ComponentFixture<T>> {
    const f = TestBed.createComponent(ecran);
    f.detectChanges();
    for (const r of serveur.match(() => true)) {
      const url = r.request.url;
      if (url === `${API_BASE}/workspaces/for-select`) r.flush(DOSSIERS);
      else if (url === `${API_BASE}/admin/utilisateurs`) r.flush([IDENTITE]);
      else if (url === `${API_BASE}/admin/roles`) r.flush([{ id: 'r1', code: 'LECTEUR', libelle: 'Lecteur', systeme: true, accesGlobal: false, permissions: [], attribue: true }]);
      else if (url === `${API_BASE}/admin/permissions`) r.flush([
        { code: 'CONSULTER', libelle: 'Consulter', categorie: 'ELEMENTAIRE' },
        { code: 'VOIR_PRIVE', libelle: 'Voir les documents privés', categorie: 'CONFIDENTIALITE' }]);
      else if (url === `${API_BASE}/admin/habilitations`) r.flush(habilitations);
      else r.flush([]);
    }
    await stable(f);
    const menu = [...(f.nativeElement as HTMLElement).querySelectorAll('select')].find(s => s.querySelector('option[value=NOEUD]'))!;
    menu.value = 'NOEUD';
    menu.dispatchEvent(new Event('change'));
    await stable(f);
    return f;
  }

  const choix = (f: ComponentFixture<unknown>) => f.debugElement.query(By.directive(ChoixRecherche)).componentInstance as ChoixRecherche;
  function choisir(f: ComponentFixture<unknown>, valeur: string): void {
    const s = [...(f.nativeElement as HTMLElement).querySelectorAll('select')].find(x => [...x.options].some(o => o.value === valeur))!;
    s.value = valeur;
    s.dispatchEvent(new Event('change'));
  }

  it('Habilitations : le dossier se choisit par son chemin, et le bon identifiant part au serveur', async () => {
    const f = await ouvrir(HabilitationsAdmin, [{
      id: 'h1', sujetType: 'UTILISATEUR', sujetId: 'u1', sujetLibelle: 'Sara Bennani', roleId: 'r1', roleCode: 'LECTEUR',
      roleLibelle: 'Lecteur', noeudId: 'a25', noeudLibelle: '2025', documentId: null, documentLibelle: null,
      ruptureHeritage: false, creeLe: '2026-12-23T10:00:00Z',
    }]);
    expect(choix(f).options().map(libelleOption)).toEqual(["Appels d'offres › 2025", 'Marchés › 2025']);
    expect(f.nativeElement.textContent).toContain("Appels d'offres › 2025");   // colonne « Cible »
    expect(f.nativeElement.querySelector('tbody')!.textContent).toContain('Espace ou dossier');   // colonne « Portée »

    const attribuer = f.nativeElement.querySelector('button.primaire') as HTMLButtonElement;
    choisir(f, 'u1');
    choisir(f, 'r1');
    await stable(f);
    expect(attribuer.disabled).toBe(true);   // le dossier manque encore
    choix(f).valeur.set('m25');
    await stable(f);
    expect(attribuer.disabled).toBe(false);
    attribuer.click();
    const post = serveur.expectOne(r => r.method === 'POST' && r.url === `${API_BASE}/admin/habilitations`);
    expect(post.request.body).toMatchObject({ sujetId: 'u1', roleId: 'r1', noeudId: 'm25', documentId: null });
  });

  it('Droits effectifs : dossier choisi, titre et origine affichés par leur chemin', async () => {
    const f = await ouvrir(DroitsEffectifsAdmin);
    choisir(f, 'u1');
    choix(f).valeur.set('m25');
    await stable(f);
    (f.nativeElement.querySelector('button.primaire') as HTMLButtonElement).click();
    const get = serveur.expectOne(r => r.url === `${API_BASE}/admin/droits-effectifs`);
    expect(get.request.params.get('noeudId')).toBe('m25');
    get.flush({
      sujetId: 'u1', sujet: 'Sara Bennani', cible: 'NOEUD', cibleId: 'm25', cibleLibelle: '2025', permissions: ['CONSULTER'],
      origines: [{ nature: 'HERITAGE', role: 'LECTEUR', habilitationId: 'h1', noeudAttributionId: 'a25', noeudAttribution: '2025', via: null, viaLibelle: null, permissions: ['CONSULTER'] }],
      emplacements: [], confidentialite: { niveau: 'PRIVE', autorise: true, motif: 'VOIR_PRIVE' },
      administration: [], rolesGlobaux: [], roles: ['LECTEUR'],
      accesGlobal: false, voirPrive: false, voirConfidentiel: false,
    });
    await stable(f);
    expect(f.nativeElement.textContent).toContain('Sara Bennani — Marchés › 2025');
    expect(f.nativeElement.textContent).toContain("posée sur « Appels d'offres › 2025 »");
    // Des mots, jamais les codes : « Consulter », « Lecteur ».
    expect(f.nativeElement.querySelector('.marque.accorde')!.textContent).toBe('Consulter');
    expect(f.nativeElement.textContent).toContain('Rôles détenus : Lecteur');
    expect(f.nativeElement.textContent).toContain('la personne a la permission « Voir les documents privés »');
    expect(f.nativeElement.textContent).not.toMatch(/CONSULTER|LECTEUR|VOIR_PRIVE/);
  });
});
