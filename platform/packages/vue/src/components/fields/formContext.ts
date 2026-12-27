import type { InjectionKey } from 'vue';
import type { FormView } from '@dynamia-tools/ui-core';

/** The form a field belongs to, for the fields that need to know the entity being edited. */
export const FORM_VIEW_KEY: InjectionKey<() => FormView> = Symbol('dynamia-form-view');
