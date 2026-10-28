import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.psi.KtPsiFactory
import java.io.File
fun main(args:Array<String>){
 val d=Disposer.newDisposable()
 try{
  val env=KotlinCoreEnvironment.createForProduction(d,CompilerConfiguration(),EnvironmentConfigFiles.JVM_CONFIG_FILES)
  val factory=KtPsiFactory(env.project,false)
  var errors=0;var count=0
  File(args[0]).walkTopDown().filter{it.isFile&&(it.extension=="kt"||it.extension=="kts")}.forEach {f->
   val psi=factory.createFile(f.name,f.readText(Charsets.UTF_8));val problems=PsiTreeUtil.collectElementsOfType(psi,PsiErrorElement::class.java)
   problems.forEach{println("FAIL ${f.relativeTo(File(args[0]))}: ${it.errorDescription} at ${it.textRange}");errors++};count++
  }
  println("PSI: $count Kotlin files parsed, $errors syntax errors. No Android type checking performed.")
  check(errors==0)
 }finally{Disposer.dispose(d)}
}
