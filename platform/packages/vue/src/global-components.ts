// global-components.ts
// Augments Vue's GlobalComponents interface so TypeScript / Volar recognises
// the components registered by the DynamiaVue plugin (app.component(...)).

import type NavBreadcrumbComponent from './components/NavBreadcrumb.vue';
import type NavMenuComponent from './components/NavMenu.vue';
import type CrudPageComponent from './components/CrudPage.vue';
import type ConfigPageComponent from './components/ConfigPage.vue';
import type ViewerComponent from './components/Viewer.vue';
import type FormComponent from './components/Form.vue';
import type TableComponent from './components/Table.vue';
import type TreeComponent from './components/Tree.vue';
import type CrudComponent from './components/Crud.vue';
import type FieldComponent from './components/Field.vue';
import type ActionsComponent from './components/Actions.vue';
import type DialogComponent from './components/Dialog.vue';
import type ZkEmbedComponent from './components/ZkEmbed.vue';
import type ConfirmHostComponent from './components/ConfirmHost.vue';
import type ToastHostComponent from './components/ToastHost.vue';
import type PromptHostComponent from './components/PromptHost.vue';
import type FormDialogHostComponent from './components/FormDialogHost.vue';
import type ChoiceHostComponent from './components/ChoiceHost.vue';

declare module 'vue' {
  export interface GlobalComponents {
    DynamiaViewer: typeof ViewerComponent;
    DynamiaForm: typeof FormComponent;
    DynamiaTable: typeof TableComponent;
    DynamiaTree: typeof TreeComponent;
    DynamiaCrud: typeof CrudComponent;
    DynamiaField: typeof FieldComponent;
    DynamiaActions: typeof ActionsComponent;
    DynamiaNavMenu: typeof NavMenuComponent;
    DynamiaNavBreadcrumb: typeof NavBreadcrumbComponent;
    DynamiaCrudPage: typeof CrudPageComponent;
    DynamiaConfigPage: typeof ConfigPageComponent;
    DynamiaDialog: typeof DialogComponent;
    DynamiaZkEmbed: typeof ZkEmbedComponent;
    DynamiaConfirmHost: typeof ConfirmHostComponent;
    DynamiaToastHost: typeof ToastHostComponent;
    DynamiaPromptHost: typeof PromptHostComponent;
    DynamiaFormDialogHost: typeof FormDialogHostComponent;
    DynamiaChoiceHost: typeof ChoiceHostComponent;
  }
}

// Needed to make this a module (not a script) so the augmentation is scoped correctly.
export {};

