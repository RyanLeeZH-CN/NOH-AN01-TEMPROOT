
__asm__(
".pushsection .plt,\"ax\",@progbits\n"
".byte 0\n"
".popsection\n"
".pushsection .init.plt,\"ax\",@progbits\n"
".byte 0\n"
".popsection\n"
".pushsection .text.cfi,\"ax\",@progbits\n"
".p2align 12\n"
".globl __cfi_check\n"
".type __cfi_check, %function\n"
"__cfi_check:\n"
"  ret\n"
".size __cfi_check, . - __cfi_check\n"
".popsection\n");

#include <linux/module.h>
#include <linux/vermagic.h>
#include <linux/compiler.h>

MODULE_INFO(vermagic, VERMAGIC_STRING);
MODULE_INFO(name, KBUILD_MODNAME);

__visible struct module __this_module
__attribute__((section(".gnu.linkonce.this_module"))) = {
	.name = KBUILD_MODNAME,
	.init = init_module,
#ifdef CONFIG_MODULE_UNLOAD
	.exit = cleanup_module,
#endif
	.arch = MODULE_ARCH_INIT,
};

static const struct modversion_info ____versions[]
__used
__attribute__((section("__versions"))) = {
	{ 0, "noh_ksu_dummy" },
};
