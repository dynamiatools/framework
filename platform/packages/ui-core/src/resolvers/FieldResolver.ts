// FieldResolver: resolves FieldComponent, label, required, visible, and other field attributes

import type { ViewDescriptor, ViewField, EntityMetadata } from '@dynamia-tools/sdk';
import { FieldComponent } from '../types/field.js';
import type { ResolvedField } from '../types/field.js';

/**
 * Resolves field descriptors into fully resolved ResolvedField objects.
 * Handles component type inference, label generation, and default values.
 *
 * Example:
 * <pre>{@code
 * const resolved = FieldResolver.resolveFields(descriptor, metadata);
 * }</pre>
 */
export class FieldResolver {
  /**
   * Resolve all fields from a view descriptor into ResolvedField objects.
   * @param descriptor - The view descriptor
   * @param metadata - Optional entity metadata for additional type info
   * @returns Array of resolved fields in display order
   */
  static resolveFields(descriptor: ViewDescriptor, metadata: EntityMetadata | null): ResolvedField[] {
    const fields = descriptor.fields ?? [];

    // Build a reverse map: fieldName → groupName from descriptor.fieldGroups[].fields.
    // Java serializes FieldGroup with @JsonProperty("fields") listing field names.
    const fieldGroupMap = new Map<string, string>();
    if (descriptor.fieldGroups?.length) {
      for (const fg of descriptor.fieldGroups) {
        if (fg.fields?.length) {
          for (const fieldName of fg.fields) {
            fieldGroupMap.set(fieldName, fg.name);
          }
        }
      }
    }

    return fields
      .filter(f => FieldResolver._isShown(f))
      .map((field, index) => FieldResolver.resolveField(field, index, metadata, fieldGroupMap));
  }

  /**
   * Resolve a single field descriptor.
   * @param field - The raw field descriptor
   * @param index - Field index for layout positioning
   * @param metadata - Optional entity metadata
   * @param fieldGroupMap - Optional reverse map: fieldName → groupName built from descriptor.fieldGroups
   * @returns A fully resolved field
   */
  static resolveField(field: ViewField, index: number, _metadata: EntityMetadata | null, fieldGroupMap?: Map<string, string>): ResolvedField {
    const params = field.params ?? {};
    const component = FieldResolver._asZkDraws(field, params, FieldResolver._resolveComponent(field, params));
    const label = FieldResolver._resolveLabel(field);
    const span = FieldResolver._resolveSpan(params);

    // Group: 1) fieldGroups reverse map (Java serialized), 2) field.params.group (legacy/manual)
    const group = fieldGroupMap?.get(field.name)
      ?? (typeof params['group'] === 'string' ? params['group'] : undefined);

    const resolved: ResolvedField = {
      ...field,
      resolvedComponent: component,
      resolvedLabel: label,
      gridSpan: span,
      resolvedVisible: FieldResolver._isShown(field),
      resolvedRequired: field.required === true,
      rowIndex: 0,
      colIndex: index,
    };
    if (group !== undefined) resolved.group = group;
    return resolved;
  }

  /**
   * What ZK does on top of the declared or inferred component: `params.multiline` turns a text box into a text area, and
   * a text property named `color` gets the colour list (`DefaultFieldCustomizer`).
   */
  private static _asZkDraws(field: ViewField, params: Record<string, unknown>, component: FieldComponent | string) {
    if (component !== FieldComponent.Textbox) return component;
    if (String(params['multiline']) === 'true') return FieldComponent.Textareabox;
    const isText = ['string', 'java.lang.string'].includes(String(field.fieldClass ?? '').toLowerCase());
    const name = field.name.toLowerCase();
    if (!field.component && isText && (name === 'color' || name.endsWith('.color'))) return FieldComponent.Colorbox;
    return component;
  }

  /** A `subview` field is hidden only from the ZK form grid (a child list drawn as a tab): here it is shown. */
  private static _isShown(field: ViewField): boolean {
    return field.visible !== false || (field as { subview?: boolean }).subview === true;
  }

  private static _resolveComponent(field: ViewField, params: Record<string, unknown>): FieldComponent | string {
    // 1. Direct component property on the field (mapped from Java Field.component)
    if (field.component) return field.component;

    // 2. Explicit component in params (legacy / override)
    const explicitComponent = params['component'];
    if (typeof explicitComponent === 'string' && explicitComponent) return explicitComponent;

    // 3. Entity-reference fields (Field.entity === true, e.g. a @ManyToOne pointed at another
    // domain class). Without this, they fall through to _inferComponent, which doesn't
    // recognise the target class name and defaults to Textbox — displaying the raw referenced
    // object stringified ("[object Object]") instead of a proper label or picker.
    // EntityRefPicker needs params.entityAlias to search `/api/entities/{alias}/search` — only
    // use it when the descriptor actually configured that; otherwise EntityRefLabel is the safe
    // default (read-only display of the already-loaded reference, works with zero extra config).
    // Collections of entities (many-to-many) are picked as a list of references.
    // A reference kept by id (`sellerId`) travels as {id, name}: pick it instead of typing the id
    // A stored file is uploaded, not searched: the application draws it (no component of this library stores files)
    if (String(field.fieldClass ?? '').endsWith('.EntityFile')) return 'entityfile' as FieldComponent;
    if ((field as { reference?: boolean }).reference && params['entityAlias']) return FieldComponent.EntityRefPicker;

    if (field.entity && field.collection) {
      return params['entityAlias'] ? FieldComponent.EntityRefMultiPicker : FieldComponent.Label;
    }

    if (field.entity) {
      return params['entityAlias'] ? FieldComponent.EntityRefPicker : FieldComponent.EntityRefLabel;
    }

    // 4. Infer from field class
    const fieldClass = field.fieldClass ?? '';
    return FieldResolver._inferComponent(fieldClass);
  }

  /**
   * The component that matches a field class (`java.lang.Boolean` → checkbox, a number → a number box...). It is also
   * the fallback of a front end for a descriptor component name nobody implements.
   */
  static inferComponent(fieldClass?: string | null): FieldComponent | string {
    return FieldResolver._inferComponent(fieldClass ?? '');
  }

  private static _inferComponent(fieldClass: string): FieldComponent | string {
    const lc = fieldClass.toLowerCase();
    if (lc === 'string' || lc === 'java.lang.string') return FieldComponent.Textbox;
    if (lc === 'integer' || lc === 'int' || lc === 'java.lang.integer') return FieldComponent.Intbox;
    if (lc === 'long' || lc === 'java.lang.long') return FieldComponent.Longbox;
    if (lc === 'double' || lc === 'float' || lc === 'java.lang.double' || lc === 'java.lang.float') return FieldComponent.Decimalbox;
    if (lc.includes('bigdecimal') || lc === 'java.math.bigdecimal') return FieldComponent.Decimalbox;
    if (lc === 'boolean' || lc === 'java.lang.boolean') return FieldComponent.Checkbox;
    if (lc.includes('date') || lc.includes('localdate') || lc.includes('localdatetime')) return FieldComponent.Datebox;
    if (lc.includes('enum')) return FieldComponent.Combobox;
    // Default: textbox for unknown types
    return FieldComponent.Textbox;
  }

  private static _resolveLabel(field: ViewField): string {
    // The server translates the labels for the request locale
    const localized = (field as { localizedLabel?: string }).localizedLabel;
    if (localized) return localized;
    if (field.label) return field.label;
    // Convert camelCase to Title Case
    return field.name
      .slice(field.name.lastIndexOf('.') + 1)
      .replace(/([A-Z])/g, ' $1')
      .replace(/^./, s => s.toUpperCase())
      .trim();
  }

  private static _resolveSpan(params: Record<string, unknown>): number {
    const span = params['span'];
    if (typeof span === 'number') return span;
    if (typeof span === 'string') { const n = parseInt(span, 10); return isNaN(n) ? 1 : n; }
    return 1;
  }
}
