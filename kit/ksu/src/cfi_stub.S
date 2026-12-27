/* Page-aligned no-op __cfi_check: accepts all cross-DSO CFI type IDs.
 * Must be at .text+0 so mod->cfi_check is page aligned as required by
 * add_module_to_shadow() in kernel/cfi.c.
 */
    .section .text,"ax",@progbits
    .globl __cfi_check
    .type __cfi_check, %function
    .p2align 12
__cfi_check:
    ret
    .size __cfi_check, . - __cfi_check
