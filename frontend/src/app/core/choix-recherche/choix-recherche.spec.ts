import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { GED_ICONS } from '../ged-icons';
import { ChoixRecherche, OptionChoix } from './choix-recherche';

@Component({
  imports: [ChoixRecherche],
  template: `<app-choix-recherche libelle="Dossier" [options]="options()" [(valeur)]="valeur"></app-choix-recherche>`,
})
class Hote {
  options = signal<OptionChoix[]>([]);
  valeur = signal<string | null>(null);
}

/** Remarques MMED du 23/12/2026 : choisir un dossier par son chemin complet, en tapant pour chercher. */
describe('ChoixRecherche', () => {
  const DOSSIERS: OptionChoix[] = [
    { id: 'm25', name: '2025', chemin: 'Marchés › 2025' },
    { id: 'a25', name: '2025', chemin: "Appels d'offres › 2025" },
    { id: 'a26', name: '2026', chemin: "Appels d'offres › 2026" },
    { id: 'm12', name: 'Marché 12-2025', chemin: 'Marchés › 2025 › Marché 12-2025' },
    { id: 'm2', name: 'Marché 2-2025', chemin: 'Marchés › 2025 › Marché 2-2025' },
  ];

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [Hote], providers: [provideNoopAnimations()] });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
  });

  async function creer(options = DOSSIERS, valeur: string | null = null): Promise<ComponentFixture<Hote>> {
    const f = TestBed.createComponent(Hote);
    f.componentInstance.options.set(options);
    f.componentInstance.valeur.set(valeur);
    await stable(f);
    return f;
  }

  async function stable(f: ComponentFixture<Hote>): Promise<void> {
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
  }

  const champ = (f: ComponentFixture<Hote>) => f.nativeElement.querySelector('input') as HTMLInputElement;

  async function taper(f: ComponentFixture<Hote>, texte: string): Promise<string[]> {
    champ(f).dispatchEvent(new Event('focusin'));
    champ(f).value = texte;
    champ(f).dispatchEvent(new Event('input'));
    await stable(f);
    return proposees();
  }

  /** Échap remonte jusqu'au document, où la liste l'écoute. */
  const ECHAP = () => new KeyboardEvent('keydown', { key: 'Escape', keyCode: 27, bubbles: true } as KeyboardEventInit);

  const lignes = () => [...document.querySelectorAll<HTMLElement>('.liste-choix mat-option')];
  const proposees = () => lignes().map(l => l.textContent!.trim());

  async function choisir(f: ComponentFixture<Hote>, libelle: string): Promise<void> {
    lignes().find(l => l.textContent!.trim() === libelle)!.click();
    await stable(f);
  }

  it('affiche le chemin complet : deux dossiers « 2025 » se distinguent, triés, les nombres dans l’ordre', async () => {
    const f = await creer();
    expect(await taper(f, '')).toEqual([
      "Appels d'offres › 2025", "Appels d'offres › 2026", 'Marchés › 2025', 'Marchés › 2025 › Marché 2-2025',
      'Marchés › 2025 › Marché 12-2025',
    ]);
    // Le nom du dossier ressort, le début du chemin s'efface.
    expect(lignes()[0].querySelector('.nom')?.textContent).toBe('2025');
    expect(lignes()[0].querySelector('.parents')?.textContent).toBe("Appels d'offres › ");
  });

  it('filtre en tapant, sans accents ni majuscules, puis retient le dossier choisi', async () => {
    const f = await creer();
    expect(await taper(f, 'MARCHES 2025 12')).toEqual(['Marchés › 2025 › Marché 12-2025']);
    expect(f.componentInstance.valeur()).toBeNull();   // taper ne choisit rien
    await choisir(f, 'Marchés › 2025 › Marché 12-2025');
    expect(f.componentInstance.valeur()).toBe('m12');
    expect(champ(f).value).toBe('Marchés › 2025 › Marché 12-2025');
    expect(champ(f).title).toBe('Marchés › 2025 › Marché 12-2025');
  });

  it('sans résultat, le dit ; refermer sans choisir rend le choix précédent', async () => {
    const f = await creer(DOSSIERS, 'a26');
    expect(champ(f).value).toBe("Appels d'offres › 2026");
    expect(await taper(f, 'zzz')).toEqual(['Aucun résultat']);
    champ(f).dispatchEvent(ECHAP());
    await stable(f);
    expect(f.componentInstance.valeur()).toBe('a26');
    expect(champ(f).value).toBe("Appels d'offres › 2026");
  });

  it('se vide par la croix, ou en effaçant le texte', async () => {
    const f = await creer(DOSSIERS, 'a26');
    (f.nativeElement.querySelector('button.effacer') as HTMLButtonElement).click();
    await stable(f);
    expect(f.componentInstance.valeur()).toBeNull();
    expect(champ(f).value).toBe('');
    expect(f.nativeElement.querySelector('button.effacer')).toBeNull();

    f.componentInstance.valeur.set('m25');
    await stable(f);
    expect(champ(f).value).toBe('Marchés › 2025');
    await taper(f, '');
    champ(f).dispatchEvent(ECHAP());
    await stable(f);
    expect(f.componentInstance.valeur()).toBeNull();
  });

  it('cliquer sur un choix déjà fait sélectionne son texte : taper le remplace', async () => {
    const f = await creer(DOSSIERS, 'a26');
    champ(f).click();
    expect([champ(f).selectionStart, champ(f).selectionEnd]).toEqual([0, "Appels d'offres › 2026".length]);
    await taper(f, 'march');   // recherche en cours : un nouveau clic ne resélectionne pas
    champ(f).setSelectionRange(2, 2);
    champ(f).click();
    expect([champ(f).selectionStart, champ(f).selectionEnd]).toEqual([2, 2]);
  });

  it('la liste arrivée après le choix (lien partagé) affiche le bon libellé', async () => {
    const f = await creer([], 'a25');
    expect(champ(f).value).toBe('');
    f.componentInstance.options.set(DOSSIERS);
    await stable(f);
    expect(champ(f).value).toBe("Appels d'offres › 2025");
    expect(f.componentInstance.valeur()).toBe('a25');
  });

  it('au-delà de 200 lignes, invite à préciser', async () => {
    const f = await creer(Array.from({ length: 230 }, (_, i) => ({ id: `d${i}`, name: `Dossier ${i}` })));
    const l = await taper(f, '');
    expect(l.length).toBe(201);
    expect(l.at(-1)).toBe('… 30 de plus : tapez pour préciser');
    expect(await taper(f, 'dossier 229')).toEqual(['Dossier 229']);
  });
});
