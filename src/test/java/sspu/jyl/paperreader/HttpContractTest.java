package sspu.jyl.paperreader;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class HttpContractTest {
  // The snapshot comes from the merged master. Review changes alongside the browser callers.
  @Test
  void routesAndBindingsRemainCompatible() throws Exception {
    var baseline =
        new ClassPathResource("http-contract.txt").getContentAsString(StandardCharsets.UTF_8);
    assertEquals(baseline.lines().toList(), new Routes().bindings());
  }

  static class Routes extends RequestMappingHandlerMapping {
    List<String> bindings() throws Exception {
      var scan = new ClassPathScanningCandidateComponentProvider(false);
      scan.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
      List<String> routes = new ArrayList<>();
      for (var bean : scan.findCandidateComponents("sspu.jyl.paperreader")) {
        var controller = Class.forName(bean.getBeanClassName());
        for (var method : controller.getDeclaredMethods()) {
          var info = getMappingForMethod(method, controller);
          if (info == null) continue;
          var args =
              Arrays.stream(method.getParameters())
                  .map(Routes::binding)
                  .filter(s -> !s.isEmpty())
                  .collect(Collectors.joining(" "));
          for (String path : info.getPatternValues())
            for (var verb : info.getMethodsCondition().getMethods()) {
              String produces =
                  String.join(
                      ",",
                      info.getProducesCondition().getProducibleMediaTypes().stream()
                          .map(Object::toString)
                          .sorted()
                          .toList());
              routes.add(
                  (verb + " " + path + " " + args + (produces.isEmpty() ? "" : " -> " + produces))
                      .strip());
            }
        }
      }
      return routes.stream().sorted().toList();
    }

    private static String binding(Parameter p) {
      String name = p.getName();
      String type = p.getType().getSimpleName();
      if (p.isAnnotationPresent(RequestBody.class))
        return "json("
            + Arrays.stream(p.getType().getRecordComponents())
                .map(c -> c.getName() + ":" + c.getType().getSimpleName())
                .collect(Collectors.joining(","))
            + ")";
      if (p.isAnnotationPresent(PathVariable.class)) return "path:" + name + ":" + type;
      if (p.isAnnotationPresent(RequestAttribute.class)) return "session:" + name + ":" + type;
      var param = p.getAnnotation(RequestParam.class);
      if (param == null) return "";
      if (!param.name().isEmpty()) name = param.name();
      if (!param.value().isEmpty()) name = param.value();
      var suffix =
          !ValueConstants.DEFAULT_NONE.equals(param.defaultValue())
              ? "=" + param.defaultValue()
              : param.required() ? "" : "?";
      return "param:" + name + ":" + type + suffix;
    }
  }
}
