import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, Validators } from '@angular/forms';
import { MatIconRegistry } from '@angular/material/icon';
import { MatAutocompleteTrigger } from '@angular/material/autocomplete';
import { By, DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { GED_ICONS } from '../ged-icons';
import { ChampRecherche } from './champ-recherche';

@Component({
  imports: [ChampRecherche],
  template: `<app-champ-recherche libelle="Type de document" erreur="Obligatoire" [obligatoire]="true"
                                  [controle]="type" [options]="types()"></app-champ-recherche>`,
})
class Hote {
  type = new FormControl<string | null>(null, Validators.required);
  types = signal([
    { id: 'm', name: 'Marché' }, { id: 'fm', name: 'Facture de marché' }, { id: 'd', name: 'Décompte de marché' },
    { id: 'fb', name: 'FACTURE_BUREAU_ORDRE' }, { id: 'os', name: 'OS de marché' },
  ]);
}

/** Choix du type de document avec recherche (demande MMED du 25/12/2026). */
describe('ChampRecherche', () => {
  let f: ComponentFixture<Hote>;
  const champ = () => f.nativeElement.querySelector('input') as HTMLInputElement;
  const lignes = () => [...document.querySelectorAll('.cdk-overlay-container mat-option')].map(o => o.textContent!.trim());

  async function stable(): Promise<void> { f.detectChanges(); await f.whenStable(); f.detectChanges(); }
  async function taper(texte: string): Promise<void> {
    champ().focus();
    champ().dispatchEvent(new Event('focusin'));
    champ().value = texte;
    champ().dispatchEvent(new Event('input'));
    await stable();
  }
  async function quitter(): Promise<void> {
    f.debugElement.query(By.directive(MatAutocompleteTrigger)).injector.get(MatAutocompleteTrigger).closePanel();
    champ().dispatchEvent(new Event('blur'));
    await stable();
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({ imports: [Hote], providers: [provideNoopAnimations()] });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    f = TestBed.createComponent(Hote);
    await stable();
  });

  it('taper réduit la liste, sans tenir compte des accents ni des majuscules', async () => {
    await taper('facture');
    expect(lignes()).toEqual(['Facture de marché', 'FACTURE_BUREAU_ORDRE']);
    await taper('marche fact');
    expect(lignes()).toEqual(['Facture de marché']);
    await taper('xyz');
    expect(lignes()).toEqual(['Aucun résultat']);
  });

  it('choisir une ligne remplit le contrôle ; taper sans choisir ne change rien', async () => {
    await taper('facture de');
    expect(f.componentInstance.type.value).toBeNull();
    (document.querySelector('.cdk-overlay-container mat-option') as HTMLElement).click();
    await stable();
    expect(f.componentInstance.type.value).toBe('fm');
    expect(champ().value).toBe('Facture de marché');

    await taper('os');
    await quitter();
    expect(f.componentInstance.type.value).toBe('fm');
    expect(champ().value).toBe('Facture de marché');
  });

  it('champ vidé : plus de choix, et l\'erreur s\'affiche', async () => {
    f.componentInstance.type.setValue('os');
    await stable();
    await taper('O');
    await taper('');
    await quitter();
    expect(f.componentInstance.type.value).toBeNull();
    expect((f.nativeElement as HTMLElement).querySelector('mat-error')?.textContent).toBe('Obligatoire');
  });

  it('suit la valeur, la liste et le verrouillage posés par le formulaire', async () => {
    const types = f.componentInstance.types();
    f.componentInstance.types.set([]);
    f.componentInstance.type.setValue('d', { emitEvent: false });
    f.componentInstance.type.disable({ emitEvent: false });
    await stable();
    expect(champ().disabled).toBe(true);
    f.componentInstance.types.set(types);
    await stable();
    expect(champ().value).toBe('Décompte de marché');
  });
});
