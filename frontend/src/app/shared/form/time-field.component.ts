import { ChangeDetectionStrategy, Component, input, OnChanges, output, signal } from '@angular/core';
import { padTwoDigits } from '../utils/date.utils';

/** 24-hour HH:mm; seconds are accepted to preserve existing precise timestamps. */
export function parseTime(text: string): string {
  const match = /^(\d{1,2}):(\d{2})(?::(\d{2}))?$/.exec(text.trim());
  if (!match) return '';
  const hour = Number(match[1]), minute = Number(match[2]), second = Number(match[3] ?? 0);
  if (hour > 23 || minute > 59 || second > 59) return '';
  return `${padTwoDigits(hour)}:${padTwoDigits(minute)}` + (match[3] ? `:${padTwoDigits(second)}` : '');
}

export function toDisplayTime(value: string): string { return parseTime(value); }
let nextTimeField = 0;

@Component({
  selector: 'app-time-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'time-field' },
  template: `
    <input class="time-input" type="text" inputmode="text" autocomplete="off" placeholder="HH:mm" maxlength="8"
      [attr.list]="listId" [attr.aria-label]="label()" [attr.aria-invalid]="invalid() || (!!text() && !valid()) || null"
      [attr.aria-describedby]="describedBy() || null"
      [value]="text()" (input)="type($any($event.target).value)" (blur)="normalize()"
      (keydown.enter)="$event.preventDefault(); normalize()" />
    <datalist [id]="listId">
      @for (time of suggestions; track time) { <option [value]="time"></option> }
    </datalist>
  `,
  styles: `.time-input { width: 100%; min-width: 0; font-variant-numeric: tabular-nums; }`,
})
export class TimeFieldComponent implements OnChanges {
  readonly value = input('');
  readonly label = input.required<string>();
  readonly invalid = input(false);
  readonly describedBy = input('');
  readonly valueChange = output<string>();
  protected readonly text = signal('');
  protected readonly listId = 'time-options-' + nextTimeField++;
  protected readonly suggestions = Array.from({ length: 96 }, (_, i) =>
    padTwoDigits(Math.floor(i / 4)) + ':' + padTwoDigits((i % 4) * 15));
  protected valid(): boolean { return !!parseTime(this.text()); }
  ngOnChanges(): void {
    if (parseTime(this.text()) !== this.value()) this.text.set(toDisplayTime(this.value()));
  }
  protected type(value: string): void {
    this.text.set(value);
    this.valueChange.emit(parseTime(value));
  }
  protected normalize(): void {
    const parsed = parseTime(this.text());
    if (parsed) this.text.set(parsed);
  }
}
