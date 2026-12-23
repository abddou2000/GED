import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { MatIconRegistry } from '@angular/material/icon';
import { By, DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { API_BASE } from '../../../core/api';
import { ChoixRecherche } from '../../../core/choix-recherche/choix-recherche';
import { GED_ICONS } from '../../../core/ged-icons';
import { TreeNode } from '../workspace.model';
import { DeplacerDossier, DonneesDeplacement } from './deplacer-dossier';

/** Remarque MMED du 23/12/2026 : « Déplacer sous… » ne montrait que des noms, « 2025 » y revenait plusieurs fois. */
describe('DeplacerDossier', () => {
  let serveur: HttpTestingController;
  const fermer = vi.fn();

  const noeud = (id: string, name: string, parentId: string | null, children: TreeNode[] = []): TreeNode =>
    ({ id, name, status: 'ACTIF', parentId, children });
  const AO: TreeNode = noeud('ao2', 'AO 02-2025', 'a25', [noeud('prep', 'PREPARATION', 'ao2')]);
  const DOSSIERS = [
    { id: 'a', name: "Appels d'offres", chemin: "Appels d'offres" },
    { id: 'a25', name: '2025', chemin: "Appels d'offres › 2025" },
    { id: 'a26', name: '2026', chemin: "Appels d'offres › 2026" },
    { id: 'ao2', name: 'AO 02-2025', chemin: "Appels d'offres › 2025 › AO 02-2025" },
    { id: 'prep', name: 'PREPARATION', chemin: "Appels d'offres › 2025 › AO 02-2025 › PREPARATION" },
    { id: 'm25', name: '2025', chemin: 'Marchés › 2025' },
  ];

  function ouvrir(modif: Partial<DonneesDeplacement> = {}): ComponentFixture<DeplacerDossier> {
    const data: DonneesDeplacement = { dossier: AO, dossiers: DOSSIERS, racine: true, ...modif };
    TestBed.configureTestingModule({
      imports: [DeplacerDossier],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations(),
        { provide: MAT_DIALOG_DATA, useValue: data }, { provide: MatDialogRef, useValue: { close: fermer } }],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
    fermer.mockReset();
    const f = TestBed.createComponent(DeplacerDossier);
    f.detectChanges();
    return f;
  }

  const choix = (f: ComponentFixture<DeplacerDossier>) =>
    f.debugElement.query(By.directive(ChoixRecherche)).componentInstance as ChoixRecherche;
  const bouton = (f: ComponentFixture<DeplacerDossier>) =>
    f.nativeElement.querySelector('button.confirmer') as HTMLButtonElement;

  it('propose les dossiers par leur chemin ; ni lui-même, ni ses sous-dossiers, ni son parent actuel', () => {
    const f = ouvrir();
    expect(f.nativeElement.textContent).toContain("Emplacement actuel : Appels d'offres › 2025 › AO 02-2025");
    expect(choix(f).options().map(o => o.chemin ?? o.name))
      .toEqual(['Racine (aucun dossier parent)', "Appels d'offres", "Appels d'offres › 2026", 'Marchés › 2025']);
    expect(bouton(f).disabled).toBe(true);
  });

  it('la racine : seulement avec la gestion des espaces, et pour un dossier qui n’y est pas déjà', () => {
    expect(choix(ouvrir({ racine: false })).options().some(o => o.id === 'RACINE')).toBe(false);
    TestBed.resetTestingModule();
    expect(choix(ouvrir({ dossier: noeud('a', "Appels d'offres", null) })).options().some(o => o.id === 'RACINE')).toBe(false);
  });

  it('montre le nouvel emplacement, déplace (PATCH /workspaces/{id}/parent) et se ferme', () => {
    const f = ouvrir();
    choix(f).valeur.set('m25');
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Nouvel emplacement : Marchés › 2025 › AO 02-2025');
    bouton(f).click();
    const req = serveur.expectOne(r => r.method === 'PATCH' && r.url === `${API_BASE}/workspaces/ao2/parent`);
    expect(req.request.body).toEqual({ parentId: 'm25' });
    req.flush({});
    expect(fermer).toHaveBeenCalledWith(true);
  });

  it('vers la racine : parentId nul ; refus du serveur affiché dans la fenêtre, qui reste ouverte', () => {
    const f = ouvrir();
    choix(f).valeur.set('RACINE');
    f.detectChanges();
    bouton(f).click();
    const req = serveur.expectOne(r => r.method === 'PATCH');
    expect(req.request.body).toEqual({ parentId: null });
    req.flush({ code: 'NOM_DEJA_UTILISE', detail: 'Un dossier « AO 02-2025 » existe déjà à cet emplacement.' },
      { status: 409, statusText: 'Conflit' });
    f.detectChanges();
    expect(f.nativeElement.querySelector('.erreur')?.textContent).toContain('existe déjà à cet emplacement');
    expect(fermer).not.toHaveBeenCalled();
    expect(bouton(f).disabled).toBe(false);
  });
});
